// Apple Silicon power (Energy Model) and CPU clocks (CPU Core Performance States) from libIOReport.
// libIOReport is private, so it is loaded at run time: on Intel Macs or a changed API this simply reports nothing.
#include "CMacSys.h"

#include <CoreFoundation/CoreFoundation.h>
#include <IOKit/IOKitLib.h>
#include <dlfcn.h>
#include <mach/mach_time.h>
#include <string.h>

typedef CFDictionaryRef (*fn_copy_channels)(CFStringRef, CFStringRef, uint64_t, uint64_t, uint64_t);
typedef void (*fn_merge)(CFMutableDictionaryRef, CFDictionaryRef, CFTypeRef);
typedef void *(*fn_subscribe)(void *, CFMutableDictionaryRef, CFMutableDictionaryRef *, uint64_t, CFTypeRef);
typedef CFDictionaryRef (*fn_samples)(void *, CFMutableDictionaryRef, CFTypeRef);
typedef CFDictionaryRef (*fn_delta)(CFDictionaryRef, CFDictionaryRef, CFTypeRef);
typedef CFStringRef (*fn_str)(CFDictionaryRef);
typedef int64_t (*fn_int)(CFDictionaryRef, int32_t);
typedef int32_t (*fn_count)(CFDictionaryRef);
typedef CFStringRef (*fn_state_name)(CFDictionaryRef, int32_t);
typedef int64_t (*fn_residency)(CFDictionaryRef, int32_t);

static struct {
    fn_copy_channels copy_channels;
    fn_merge merge;
    fn_subscribe subscribe;
    fn_samples samples;
    fn_delta delta;
    fn_str group, subgroup, name, unit;
    fn_int int_value;
    fn_count state_count;
    fn_state_name state_name;
    fn_residency residency;
} R;

static int g_state; /* 0 = not tried, 1 = ready, -1 = unavailable */
static void *g_sub;
static CFMutableDictionaryRef g_subbed;
static CFDictionaryRef g_prev;
static uint64_t g_prev_t;

#define MAXF 32
static double g_efreq[MAXF], g_pfreq[MAXF];
static int g_ne, g_np;

static int load_lib(void) {
    void *h = dlopen("/usr/lib/libIOReport.dylib", RTLD_LAZY);
    if (!h) return -1;
#define SYM(field, name) R.field = (__typeof__(R.field))dlsym(h, name); if (!R.field) return -1;
    SYM(copy_channels, "IOReportCopyChannelsInGroup")
    SYM(merge, "IOReportMergeChannels")
    SYM(subscribe, "IOReportCreateSubscription")
    SYM(samples, "IOReportCreateSamples")
    SYM(delta, "IOReportCreateSamplesDelta")
    SYM(group, "IOReportChannelGetGroup")
    SYM(subgroup, "IOReportChannelGetSubGroup")
    SYM(name, "IOReportChannelGetChannelName")
    SYM(unit, "IOReportChannelGetUnitLabel")
    SYM(int_value, "IOReportSimpleGetIntegerValue")
    SYM(state_count, "IOReportStateGetCount")
    SYM(state_name, "IOReportStateGetNameForIndex")
    SYM(residency, "IOReportStateGetResidency")
#undef SYM
    return 0;
}

/* DVFS tables of the E and P clusters: pairs of (frequency, voltage) in the pmgr node. */
static int read_table(CFDictionaryRef props, const char *key, double *out) {
    CFStringRef k = CFStringCreateWithCString(NULL, key, kCFStringEncodingUTF8);
    CFTypeRef v = CFDictionaryGetValue(props, k);
    CFRelease(k);
    if (!v || CFGetTypeID(v) != CFDataGetTypeID()) return 0;
    const uint8_t *b = CFDataGetBytePtr((CFDataRef)v);
    CFIndex len = CFDataGetLength((CFDataRef)v);
    int n = 0;
    uint32_t maxf = 0;
    for (CFIndex i = 0; i + 8 <= len && n < MAXF; i += 8) {
        uint32_t f;
        memcpy(&f, b + i, 4);
        if (f == 0) continue;
        out[n++] = f;
        if (f > maxf) maxf = f;
    }
    // M1–M3 store Hz, M4 stores kHz
    double div = maxf > 100000000u ? 1e6 : 1e3;
    for (int i = 0; i < n; i++) out[i] /= div;
    return n;
}

static void load_freqs(void) {
    io_iterator_t it = 0;
    if (IOServiceGetMatchingServices(MACH_PORT_NULL, IOServiceMatching("AppleARMIODevice"), &it) != KERN_SUCCESS) return;
    io_object_t e;
    while ((e = IOIteratorNext(it)) != 0) {
        io_name_t name;
        if (IORegistryEntryGetName(e, name) == KERN_SUCCESS && strcmp(name, "pmgr") == 0) {
            CFMutableDictionaryRef p = NULL;
            if (IORegistryEntryCreateCFProperties(e, &p, kCFAllocatorDefault, 0) == KERN_SUCCESS && p) {
                g_ne = read_table(p, "voltage-states1-sram", g_efreq);
                g_np = read_table(p, "voltage-states5-sram", g_pfreq);
                CFRelease(p);
            }
        }
        IOObjectRelease(e);
    }
    IOObjectRelease(it);
}

static int setup(void) {
    if (load_lib() != 0) return -1;
    CFDictionaryRef energy = R.copy_channels(CFSTR("Energy Model"), NULL, 0, 0, 0);
    if (!energy) return -1;
    CFMutableDictionaryRef chans = CFDictionaryCreateMutableCopy(kCFAllocatorDefault, 0, energy);
    CFRelease(energy);
    CFDictionaryRef cpu = R.copy_channels(CFSTR("CPU Stats"), CFSTR("CPU Core Performance States"), 0, 0, 0);
    if (cpu) {
        R.merge(chans, cpu, NULL);
        CFRelease(cpu);
    }
    g_sub = R.subscribe(NULL, chans, &g_subbed, 0, NULL);
    CFRelease(chans);
    if (!g_sub || !g_subbed) return -1;
    load_freqs();
    return 0;
}

static int has_prefix(const char *s, const char *p) { return strncmp(s, p, strlen(p)) == 0; }
static int has_suffix(const char *s, const char *p) {
    size_t a = strlen(s), b = strlen(p);
    return a >= b && strcmp(s + a - b, p) == 0;
}

static double to_joules(int64_t v, const char *unit) {
    if (strcmp(unit, "mJ") == 0) return v / 1e3;
    if (strcmp(unit, "uJ") == 0) return v / 1e6;
    if (strcmp(unit, "nJ") == 0) return v / 1e9;
    return -1;
}

static void cfs(CFStringRef s, char *out, int len) {
    out[0] = 0;
    if (s) CFStringGetCString(s, out, len, kCFStringEncodingUTF8);
}

/* Average active frequency of one core channel, weighted by residency; 0 when idle. */
static double core_freq(CFDictionaryRef ch, const double *freqs, int nf, double *active_share) {
    int32_t n = R.state_count(ch);
    double total = 0, active = 0, weighted = 0;
    int offset = -1;
    for (int32_t i = 0; i < n; i++) {
        char st[32];
        cfs(R.state_name(ch, i), st, sizeof(st));
        double r = (double)R.residency(ch, i);
        total += r;
        int idle = strcmp(st, "IDLE") == 0 || strcmp(st, "DOWN") == 0 || strcmp(st, "OFF") == 0;
        if (idle) continue;
        if (offset < 0) offset = i;
        int fi = i - offset;
        if (fi >= 0 && fi < nf && r > 0) {
            weighted += freqs[fi] * r;
            active += r;
        }
    }
    *active_share = total > 0 ? active / total : 0;
    return active > 0 ? weighted / active : 0;
}

int mt_power(mt_power_t *out) {
    out->cpu_w = out->gpu_w = out->ane_w = out->dram_w = -1;
    out->ecpu_mhz = out->pcpu_mhz = out->cpu_mhz = 0;
    if (g_state == 0) g_state = setup() == 0 ? 1 : -1;
    if (g_state != 1) return -1;

    CFDictionaryRef cur = R.samples(g_sub, g_subbed, NULL);
    if (!cur) return -1;
    uint64_t now = mach_absolute_time();
    if (!g_prev) {
        g_prev = cur;
        g_prev_t = now;
        return -1;
    }
    static mach_timebase_info_data_t tb;
    if (tb.denom == 0) mach_timebase_info(&tb);
    double dt = (double)(now - g_prev_t) * tb.numer / tb.denom / 1e9;
    CFDictionaryRef delta = R.delta(g_prev, cur, NULL);
    CFRelease(g_prev);
    g_prev = cur;
    g_prev_t = now;
    if (!delta) return -1;
    if (dt <= 0.05) { CFRelease(delta); return -1; }

    double cpu_j = 0, cluster_j = 0, gpu_j = 0, ane_j = 0, dram_j = 0;
    int any_mj = 0; /* macOS 27 on M3 leaves every mJ channel at 0: then CPU, ANE and DRAM are unknown, not 0 W */
    int got_cpu = 0, got_gpu = 0, got_ane = 0, got_dram = 0;
    double e_sum = 0, e_w = 0, p_sum = 0, p_w = 0, all_sum = 0;
    int all_n = 0;

    CFArrayRef items = (CFArrayRef)CFDictionaryGetValue(delta, CFSTR("IOReportChannels"));
    CFIndex n = items && CFGetTypeID(items) == CFArrayGetTypeID() ? CFArrayGetCount(items) : 0;
    for (CFIndex i = 0; i < n; i++) {
        CFDictionaryRef ch = (CFDictionaryRef)CFArrayGetValueAtIndex(items, i);
        char group[64], sub[64], name[64], unit[16];
        cfs(R.group(ch), group, sizeof(group));
        cfs(R.subgroup(ch), sub, sizeof(sub));
        cfs(R.name(ch), name, sizeof(name));
        if (strcmp(group, "Energy Model") == 0) {
            cfs(R.unit(ch), unit, sizeof(unit));
            double j = to_joules(R.int_value(ch, 0), unit);
            if (j < 0) continue;
            if (j > 0 && strcmp(unit, "mJ") == 0) any_mj = 1;
            if (has_suffix(name, "CPU Energy")) { cpu_j += j; got_cpu = 1; }
            // some chips leave "CPU Energy" at 0 and count per cluster (EACC_CPU, PACC0_CPU…)
            else if (strstr(name, "CPU")) { cluster_j += j; got_cpu = 1; }
            else if (strcmp(name, "GPU Energy") == 0 || strcmp(name, "GPU") == 0) { gpu_j += j; got_gpu = 1; }
            else if (has_prefix(name, "ANE")) { ane_j += j; got_ane = 1; }
            else if (has_prefix(name, "DRAM")) { dram_j += j; got_dram = 1; }
        } else if (strcmp(group, "CPU Stats") == 0 && strcmp(sub, "CPU Core Performance States") == 0) {
            int ecore = has_prefix(name, "ECPU") || has_prefix(name, "EACC");
            int pcore = has_prefix(name, "PCPU") || has_prefix(name, "PACC");
            if (!ecore && !pcore) continue;
            double share = 0;
            double f = ecore ? core_freq(ch, g_efreq, g_ne, &share) : core_freq(ch, g_pfreq, g_np, &share);
            if (f <= 0) continue;
            if (ecore) { e_sum += f * share; e_w += share; }
            else { p_sum += f * share; p_w += share; }
            if (share > 0.02) { all_sum += f; all_n++; }
        }
    }
    CFRelease(delta);
    double cpu = cpu_j > 0 ? cpu_j : cluster_j;
    if (got_cpu && (cpu > 0 || any_mj)) out->cpu_w = cpu / dt;
    if (got_gpu && (gpu_j > 0 || any_mj)) out->gpu_w = gpu_j / dt;
    if (got_ane && any_mj) out->ane_w = ane_j / dt;
    if (got_dram && any_mj) out->dram_w = dram_j / dt;
    out->ecpu_mhz = e_w > 0 ? e_sum / e_w : 0;
    out->pcpu_mhz = p_w > 0 ? p_sum / p_w : 0;
    out->cpu_mhz = all_n > 0 ? all_sum / all_n : (out->pcpu_mhz > 0 ? out->pcpu_mhz : out->ecpu_mhz);
    return 0;
}
