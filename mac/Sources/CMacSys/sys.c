// CPU ticks, memory, uptime, OS version, processes, network counters, screen lock.
#include "CMacSys.h"

#include <dlfcn.h>
#include <libproc.h>
#include <mach/mach.h>
#include <mach/mach_time.h>
#include <net/if.h>
#include <net/route.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/sysctl.h>
#include <sys/time.h>

int mt_cpu_ticks(uint64_t *busy, uint64_t *total, int max) {
    natural_t n = 0;
    processor_info_array_t info = NULL;
    mach_msg_type_number_t count = 0;
    if (host_processor_info(mach_host_self(), PROCESSOR_CPU_LOAD_INFO, &n, &info, &count) != KERN_SUCCESS) return 0;
    int k = 0;
    for (natural_t i = 0; i < n && k < max; i++, k++) {
        uint32_t user = (uint32_t)info[CPU_STATE_MAX * i + CPU_STATE_USER];
        uint32_t sys = (uint32_t)info[CPU_STATE_MAX * i + CPU_STATE_SYSTEM];
        uint32_t nice = (uint32_t)info[CPU_STATE_MAX * i + CPU_STATE_NICE];
        uint32_t idle = (uint32_t)info[CPU_STATE_MAX * i + CPU_STATE_IDLE];
        busy[k] = (uint64_t)user + sys + nice;
        total[k] = busy[k] + idle;
    }
    vm_deallocate(mach_task_self(), (vm_address_t)info, count * sizeof(integer_t));
    return k;
}

static int sysctl_str(const char *name, char *out, int len) {
    size_t sz = (size_t)len;
    if (len <= 0) return -1;
    out[0] = 0;
    if (sysctlbyname(name, out, &sz, NULL, 0) != 0) return -1;
    out[len - 1] = 0;
    return 0;
}

int mt_cpu_name(char *out, int len) { return sysctl_str("machdep.cpu.brand_string", out, len); }

int mt_mem(uint64_t *used, uint64_t *total) {
    uint64_t memsize = 0;
    size_t sz = sizeof(memsize);
    if (sysctlbyname("hw.memsize", &memsize, &sz, NULL, 0) != 0) return -1;
    vm_statistics64_data_t vm;
    mach_msg_type_number_t count = HOST_VM_INFO64_COUNT;
    if (host_statistics64(mach_host_self(), HOST_VM_INFO64, (host_info64_t)&vm, &count) != KERN_SUCCESS) return -1;
    vm_size_t page = 0;
    host_page_size(mach_host_self(), &page);
    uint64_t app = vm.internal_page_count > vm.purgeable_count ? vm.internal_page_count - vm.purgeable_count : 0;
    uint64_t u = (app + vm.wire_count + vm.compressor_page_count) * (uint64_t)page;
    *used = u > memsize ? memsize : u;
    *total = memsize;
    return 0;
}

int64_t mt_uptime(void) {
    struct timeval boot;
    size_t sz = sizeof(boot);
    int mib[2] = {CTL_KERN, KERN_BOOTTIME};
    if (sysctl(mib, 2, &boot, &sz, NULL, 0) != 0) return 0;
    struct timeval now;
    gettimeofday(&now, NULL);
    return (int64_t)(now.tv_sec - boot.tv_sec);
}

int mt_os_version(char *out, int len) {
    char ver[32] = "", build[32] = "";
    sysctl_str("kern.osproductversion", ver, sizeof(ver));
    sysctl_str("kern.osversion", build, sizeof(build));
    snprintf(out, (size_t)len, "%s (%s)", ver, build);
    return 0;
}

/* ---------------------------------------------------------------- processes */

int mt_proc_count(void) {
    int n = proc_listallpids(NULL, 0);
    return n < 0 ? 0 : n;
}

int mt_procs(mt_proc_t *out, int max) {
    static mach_timebase_info_data_t tb;
    if (tb.denom == 0) mach_timebase_info(&tb);
    int cap = proc_listallpids(NULL, 0);
    if (cap <= 0) return 0;
    cap += 64;
    pid_t *pids = calloc((size_t)cap, sizeof(pid_t));
    if (!pids) return 0;
    int n = proc_listallpids(pids, cap * (int)sizeof(pid_t));
    int k = 0;
    for (int i = 0; i < n && k < max; i++) {
        pid_t pid = pids[i];
        if (pid <= 0) continue;
        mt_proc_t *p = &out[k];
        memset(p, 0, sizeof(*p));
        p->pid = pid;
        if (proc_name(pid, p->name, sizeof(p->name)) <= 0) {
            char path[PROC_PIDPATHINFO_MAXSIZE];
            if (proc_pidpath(pid, path, sizeof(path)) <= 0) continue;
            const char *slash = strrchr(path, '/');
            strncpy(p->name, slash ? slash + 1 : path, sizeof(p->name) - 1);
        }
        struct rusage_info_v2 ri;
        if (proc_pid_rusage(pid, RUSAGE_INFO_V2, (rusage_info_t *)&ri) == 0) {
            uint64_t t = ri.ri_user_time + ri.ri_system_time;
            p->cpu_ns = t * tb.numer / tb.denom;
            p->mem = ri.ri_phys_footprint;
            p->ok = 1;
        }
        k++;
    }
    free(pids);
    return k;
}

/* ---------------------------------------------------------------- network */

int mt_net_bytes(uint64_t *rx, uint64_t *tx) {
    int mib[6] = {CTL_NET, PF_ROUTE, 0, 0, NET_RT_IFLIST2, 0};
    size_t len = 0;
    if (sysctl(mib, 6, NULL, &len, NULL, 0) != 0) return -1;
    char *buf = malloc(len);
    if (!buf) return -1;
    if (sysctl(mib, 6, buf, &len, NULL, 0) != 0) { free(buf); return -1; }
    uint64_t r = 0, t = 0;
    for (char *p = buf; p < buf + len;) {
        struct if_msghdr *ifm = (struct if_msghdr *)p;
        if (ifm->ifm_msglen == 0) break;
        if (ifm->ifm_type == RTM_IFINFO2) {
            struct if_msghdr2 *if2 = (struct if_msghdr2 *)ifm;
            char name[IF_NAMESIZE] = "";
            if (if_indextoname(if2->ifm_index, name) && strncmp(name, "en", 2) == 0) {
                r += if2->ifm_data.ifi_ibytes;
                t += if2->ifm_data.ifi_obytes;
            }
        }
        p += ifm->ifm_msglen;
    }
    free(buf);
    *rx = r;
    *tx = t;
    return 0;
}

/* ---------------------------------------------------------------- session */

int mt_lock_screen(void) {
    static void (*lock)(void);
    if (!lock) {
        void *h = dlopen("/System/Library/PrivateFrameworks/login.framework/Versions/Current/login", RTLD_LAZY);
        if (h) lock = (void (*)(void))dlsym(h, "SACLockScreenImmediate");
    }
    if (!lock) return -1;
    lock();
    return 0;
}
