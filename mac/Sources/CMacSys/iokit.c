// IOKit readers: block storage counters, GPU (IOAccelerator), battery (AppleSmartBattery),
// SMC keys (temperatures, fans) and the HID temperature sensors of Apple Silicon.
#include "CMacSys.h"

#include <CoreFoundation/CoreFoundation.h>
#include <IOKit/IOKitLib.h>
#include <stdio.h>
#include <string.h>

/* ---------------------------------------------------------------- CF helpers */

static double cf_num(CFDictionaryRef d, const char *key, double def) {
    if (!d) return def;
    CFStringRef k = CFStringCreateWithCString(NULL, key, kCFStringEncodingUTF8);
    CFTypeRef v = CFDictionaryGetValue(d, k);
    CFRelease(k);
    if (!v) return def;
    if (CFGetTypeID(v) == CFNumberGetTypeID()) {
        double x = def;
        if (CFNumberIsFloatType((CFNumberRef)v)) CFNumberGetValue((CFNumberRef)v, kCFNumberDoubleType, &x);
        else {
            int64_t i = 0;
            CFNumberGetValue((CFNumberRef)v, kCFNumberSInt64Type, &i);
            x = (double)i;
        }
        return x;
    }
    if (CFGetTypeID(v) == CFBooleanGetTypeID()) return CFBooleanGetValue((CFBooleanRef)v) ? 1 : 0;
    return def;
}

static CFDictionaryRef cf_dict(CFDictionaryRef d, const char *key) {
    if (!d) return NULL;
    CFStringRef k = CFStringCreateWithCString(NULL, key, kCFStringEncodingUTF8);
    CFTypeRef v = CFDictionaryGetValue(d, k);
    CFRelease(k);
    return v && CFGetTypeID(v) == CFDictionaryGetTypeID() ? (CFDictionaryRef)v : NULL;
}

static int cf_str(CFDictionaryRef d, const char *key, char *out, int len) {
    out[0] = 0;
    if (!d) return -1;
    CFStringRef k = CFStringCreateWithCString(NULL, key, kCFStringEncodingUTF8);
    CFTypeRef v = CFDictionaryGetValue(d, k);
    CFRelease(k);
    if (!v) return -1;
    if (CFGetTypeID(v) == CFStringGetTypeID())
        return CFStringGetCString((CFStringRef)v, out, len, kCFStringEncodingUTF8) ? 0 : -1;
    if (CFGetTypeID(v) == CFDataGetTypeID()) {
        CFIndex n = CFDataGetLength((CFDataRef)v);
        if (n >= len) n = len - 1;
        memcpy(out, CFDataGetBytePtr((CFDataRef)v), (size_t)n);
        out[n] = 0;
        return 0;
    }
    return -1;
}

static CFMutableDictionaryRef props_of(io_registry_entry_t e) {
    CFMutableDictionaryRef p = NULL;
    if (IORegistryEntryCreateCFProperties(e, &p, kCFAllocatorDefault, 0) != KERN_SUCCESS) return NULL;
    return p;
}

static void trim(char *s) {
    size_t n = strlen(s);
    while (n > 0 && (s[n - 1] == ' ' || s[n - 1] == '\n')) s[--n] = 0;
    size_t i = 0;
    while (s[i] == ' ') i++;
    if (i) memmove(s, s + i, strlen(s + i) + 1);
}

/* ---------------------------------------------------------------- disks */

int mt_disks(mt_disk_t *out, int max) {
    io_iterator_t it = 0;
    if (IOServiceGetMatchingServices(MACH_PORT_NULL, IOServiceMatching("IOBlockStorageDriver"), &it) != KERN_SUCCESS) return 0;
    int k = 0;
    io_object_t drv;
    while ((drv = IOIteratorNext(it)) != 0) {
        if (k >= max) { IOObjectRelease(drv); continue; }
        mt_disk_t *d = &out[k];
        memset(d, 0, sizeof(*d));
        int skip = 0;

        io_registry_entry_t parent = 0;
        if (IORegistryEntryGetParentEntry(drv, kIOServicePlane, &parent) == KERN_SUCCESS) {
            CFMutableDictionaryRef pp = props_of(parent);
            char loc[64] = "", inter[64] = "";
            cf_str(cf_dict(pp, "Device Characteristics"), "Product Name", d->name, sizeof(d->name));
            cf_str(cf_dict(pp, "Protocol Characteristics"), "Physical Interconnect Location", loc, sizeof(loc));
            cf_str(cf_dict(pp, "Protocol Characteristics"), "Physical Interconnect", inter, sizeof(inter));
            if (strcmp(inter, "Virtual Interface") == 0 || strstr(loc, "File")) skip = 1; // disk images
            if (IOObjectConformsTo(parent, "IODiskImageBlockStorageDeviceOutKernel")) skip = 1;
            d->internal = strcmp(loc, "Internal") == 0;
            if (pp) CFRelease(pp);
            IOObjectRelease(parent);
        }
        io_registry_entry_t child = 0;
        if (IORegistryEntryGetChildEntry(drv, kIOServicePlane, &child) == KERN_SUCCESS) {
            CFMutableDictionaryRef cp = props_of(child);
            cf_str(cp, "BSD Name", d->bsd, sizeof(d->bsd));
            if (cp) CFRelease(cp);
            IOObjectRelease(child);
        }
        CFMutableDictionaryRef p = props_of(drv);
        CFDictionaryRef st = cf_dict(p, "Statistics");
        d->read = (uint64_t)cf_num(st, "Bytes (Read)", 0);
        d->write = (uint64_t)cf_num(st, "Bytes (Write)", 0);
        if (p) CFRelease(p);
        IOObjectRelease(drv);
        trim(d->name);
        if (!d->name[0]) strncpy(d->name, d->bsd[0] ? d->bsd : "Disk", sizeof(d->name) - 1);
        if (!skip) k++;
    }
    IOObjectRelease(it);
    return k;
}

/* ---------------------------------------------------------------- GPU */

int mt_gpus(mt_gpu_t *out, int max) {
    io_iterator_t it = 0;
    if (IOServiceGetMatchingServices(MACH_PORT_NULL, IOServiceMatching("IOAccelerator"), &it) != KERN_SUCCESS) return 0;
    int k = 0;
    io_object_t acc;
    while ((acc = IOIteratorNext(it)) != 0) {
        if (k < max) {
            mt_gpu_t *g = &out[k];
            memset(g, 0, sizeof(*g));
            CFMutableDictionaryRef p = props_of(acc);
            CFDictionaryRef st = cf_dict(p, "PerformanceStatistics");
            g->util = cf_num(st, "Device Utilization %", -1);
            if (g->util < 0) g->util = cf_num(st, "GPU Activity(%)", -1);
            g->mem_used = cf_num(st, "In use system memory", -1);
            if (g->mem_used < 0) g->mem_used = cf_num(st, "vramUsedBytes", -1);
            g->cores = (int)cf_num(p, "gpu-core-count", 0);
            cf_str(p, "model", g->name, sizeof(g->name));
            if (!g->name[0]) {
                // Intel/AMD: the model is on the PCI parent
                io_registry_entry_t parent = 0;
                if (IORegistryEntryGetParentEntry(acc, kIOServicePlane, &parent) == KERN_SUCCESS) {
                    CFMutableDictionaryRef pp = props_of(parent);
                    cf_str(pp, "model", g->name, sizeof(g->name));
                    if (pp) CFRelease(pp);
                    IOObjectRelease(parent);
                }
            }
            trim(g->name);
            if (p) CFRelease(p);
            if (st || g->name[0]) k++;
        }
        IOObjectRelease(acc);
    }
    IOObjectRelease(it);
    return k;
}

/* ---------------------------------------------------------------- battery */

int mt_battery(mt_battery_t *out) {
    io_service_t b = IOServiceGetMatchingService(MACH_PORT_NULL, IOServiceMatching("AppleSmartBattery"));
    if (!b) return -1;
    CFMutableDictionaryRef p = props_of(b);
    IOObjectRelease(b);
    if (!p) return -1;
    int ok = cf_num(p, "BatteryInstalled", 1) != 0;
    double cur = cf_num(p, "CurrentCapacity", -1), maxc = cf_num(p, "MaxCapacity", -1);
    out->percent = cur >= 0 && maxc > 0 ? (maxc == 100 ? cur : 100.0 * cur / maxc) : -1;
    if (out->percent > 100) out->percent = 100;
    out->plugged = cf_num(p, "ExternalConnected", 0) != 0;
    out->charging = cf_num(p, "IsCharging", 0) != 0;
    double amp = cf_num(p, "InstantAmperage", 0);
    if (amp == 0) amp = cf_num(p, "Amperage", 0);
    // some models report a negative current as an unsigned number
    if (amp > 32767 && amp < 65536) amp -= 65536.0;
    else if (amp > 2147483647.0 && amp < 4294967296.0) amp -= 4294967296.0;
    double volt = cf_num(p, "Voltage", 0);
    out->watts = amp * volt / 1e6;
    double t = cf_num(p, "Temperature", -100000);
    out->temp = t > -100000 ? t / 100.0 : -1000;
    out->cycles = (int)cf_num(p, "CycleCount", -1);
    double raw = cf_num(p, "AppleRawMaxCapacity", -1);
    if (raw < 0 && maxc > 100) raw = maxc;
    double design = cf_num(p, "DesignCapacity", -1);
    out->health = raw > 0 && design > 0 ? 100.0 * raw / design : -1;
    CFRelease(p);
    return ok && out->percent >= 0 ? 0 : -1;
}

/* ---------------------------------------------------------------- SMC */

typedef struct { char major, minor, build, reserved; uint16_t release; } SMCVers;
typedef struct { uint16_t version, length; uint32_t cpuPLimit, gpuPLimit, memPLimit; } SMCPLimit;
typedef struct { uint32_t dataSize, dataType; char dataAttributes; } SMCKeyInfo;
typedef struct {
    uint32_t key;
    SMCVers vers;
    SMCPLimit pLimitData;
    SMCKeyInfo keyInfo;
    char result, status, data8;
    uint32_t data32;
    unsigned char bytes[32];
} SMCKeyData;
_Static_assert(sizeof(SMCKeyData) == 80, "SMCKeyData must match the AppleSMC user client");

enum { SMC_READ = 5, SMC_INDEX = 8, SMC_INFO = 9, SMC_CALL = 2 };

static io_connect_t g_smc;

int mt_smc_open(void) {
    if (g_smc) return 0;
    io_service_t s = IOServiceGetMatchingService(MACH_PORT_NULL, IOServiceMatching("AppleSMC"));
    if (!s) return -1;
    kern_return_t r = IOServiceOpen(s, mach_task_self(), 0, &g_smc);
    IOObjectRelease(s);
    return r == KERN_SUCCESS ? 0 : -1;
}

static int smc_call(SMCKeyData *in, SMCKeyData *out) {
    size_t sz = sizeof(*out);
    memset(out, 0, sizeof(*out));
    if (IOConnectCallStructMethod(g_smc, SMC_CALL, in, sizeof(*in), out, &sz) != KERN_SUCCESS) return -1;
    return out->result == 0 ? 0 : -1;
}

static uint32_t fourcc(const char *s) {
    return ((uint32_t)(unsigned char)s[0] << 24) | ((uint32_t)(unsigned char)s[1] << 16) |
           ((uint32_t)(unsigned char)s[2] << 8) | (uint32_t)(unsigned char)s[3];
}

static void unfourcc(uint32_t v, char *s) {
    s[0] = (char)(v >> 24); s[1] = (char)(v >> 16); s[2] = (char)(v >> 8); s[3] = (char)v; s[4] = 0;
}

/* small cache: key → size/type, so each read is one call instead of two */
#define INFO_CACHE 512
static struct { uint32_t key; SMCKeyInfo info; } g_info[INFO_CACHE];
static int g_info_n;

static int smc_info(uint32_t key, SMCKeyInfo *info) {
    for (int i = 0; i < g_info_n; i++)
        if (g_info[i].key == key) { *info = g_info[i].info; return 0; }
    SMCKeyData in, out;
    memset(&in, 0, sizeof(in));
    in.key = key;
    in.data8 = SMC_INFO;
    if (smc_call(&in, &out) != 0) return -1;
    *info = out.keyInfo;
    if (g_info_n < INFO_CACHE) { g_info[g_info_n].key = key; g_info[g_info_n].info = out.keyInfo; g_info_n++; }
    return 0;
}

static int hexdig(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

int mt_smc_read(const char *key, double *outv) {
    if (mt_smc_open() != 0 || strlen(key) != 4) return -1;
    SMCKeyInfo info;
    uint32_t k = fourcc(key);
    if (smc_info(k, &info) != 0 || info.dataSize == 0 || info.dataSize > 32) return -1;
    SMCKeyData in, out;
    memset(&in, 0, sizeof(in));
    in.key = k;
    in.keyInfo.dataSize = info.dataSize;
    in.data8 = SMC_READ;
    if (smc_call(&in, &out) != 0) return -1;
    char type[5];
    unfourcc(info.dataType, type);
    const unsigned char *b = out.bytes;
    uint32_t n = info.dataSize;
    if (strcmp(type, "flt ") == 0 && n == 4) {
        float f;
        memcpy(&f, b, 4); // little-endian on both Apple Silicon and Intel
        *outv = f;
    } else if (strcmp(type, "ui8 ") == 0 || strcmp(type, "flag") == 0) {
        *outv = b[0];
    } else if (strcmp(type, "ui16") == 0 && n == 2) {
        *outv = (b[0] << 8) | b[1];
    } else if (strcmp(type, "ui32") == 0 && n == 4) {
        *outv = (double)(((uint32_t)b[0] << 24) | ((uint32_t)b[1] << 16) | ((uint32_t)b[2] << 8) | b[3]);
    } else if ((type[0] == 'f' || type[0] == 's') && type[1] == 'p' && n == 2) {
        // fpXY / spXY: big-endian fixed point with Y fraction bits (hex digit)
        int frac = hexdig(type[3]);
        if (frac < 0) return -1;
        if (type[0] == 's') {
            int16_t v = (int16_t)((b[0] << 8) | b[1]);
            *outv = v / (double)(1 << frac);
        } else {
            uint16_t v = (uint16_t)((b[0] << 8) | b[1]);
            *outv = v / (double)(1 << frac);
        }
    } else {
        return -1;
    }
    return 0;
}

int mt_smc_key_count(void) {
    double n = 0;
    if (mt_smc_read("#KEY", &n) != 0) return 0;
    return (int)n;
}

int mt_smc_key_at(int index, char *key, char *type) {
    if (mt_smc_open() != 0) return -1;
    SMCKeyData in, out;
    memset(&in, 0, sizeof(in));
    in.data8 = SMC_INDEX;
    in.data32 = (uint32_t)index;
    if (smc_call(&in, &out) != 0) return -1;
    unfourcc(out.key, key);
    SMCKeyInfo info;
    if (smc_info(out.key, &info) != 0) return -1;
    unfourcc(info.dataType, type);
    return 0;
}

/* ---------------------------------------------------------------- HID temperature sensors */

typedef struct __IOHIDEvent *IOHIDEventRef;
typedef struct __IOHIDServiceClient *IOHIDServiceClientRef;
typedef struct __IOHIDEventSystemClient *IOHIDEventSystemClientRef;
extern IOHIDEventSystemClientRef IOHIDEventSystemClientCreate(CFAllocatorRef allocator);
extern int IOHIDEventSystemClientSetMatching(IOHIDEventSystemClientRef client, CFDictionaryRef match);
extern CFArrayRef IOHIDEventSystemClientCopyServices(IOHIDEventSystemClientRef client);
extern IOHIDEventRef IOHIDServiceClientCopyEvent(IOHIDServiceClientRef service, int64_t type, int32_t options, int64_t timestamp);
extern CFTypeRef IOHIDServiceClientCopyProperty(IOHIDServiceClientRef service, CFStringRef property);
extern double IOHIDEventGetFloatValue(IOHIDEventRef event, int32_t field);

#define HID_EVENT_TEMPERATURE 15

static IOHIDEventSystemClientRef g_hid;
static CFArrayRef g_hid_services;

int mt_hid_temps(mt_temp_t *out, int max) {
    if (!g_hid) {
        g_hid = IOHIDEventSystemClientCreate(kCFAllocatorDefault);
        if (!g_hid) return 0;
        int page = 0xff00, usage = 5; // AppleVendor / TemperatureSensor
        CFNumberRef np = CFNumberCreate(NULL, kCFNumberIntType, &page);
        CFNumberRef nu = CFNumberCreate(NULL, kCFNumberIntType, &usage);
        const void *keys[] = {CFSTR("PrimaryUsagePage"), CFSTR("PrimaryUsage")};
        const void *vals[] = {np, nu};
        CFDictionaryRef match = CFDictionaryCreate(NULL, keys, vals, 2, &kCFTypeDictionaryKeyCallBacks, &kCFTypeDictionaryValueCallBacks);
        IOHIDEventSystemClientSetMatching(g_hid, match);
        CFRelease(match);
        CFRelease(np);
        CFRelease(nu);
        g_hid_services = IOHIDEventSystemClientCopyServices(g_hid);
    }
    if (!g_hid_services) return 0;
    int k = 0;
    CFIndex n = CFArrayGetCount(g_hid_services);
    for (CFIndex i = 0; i < n && k < max; i++) {
        IOHIDServiceClientRef s = (IOHIDServiceClientRef)CFArrayGetValueAtIndex(g_hid_services, i);
        IOHIDEventRef ev = IOHIDServiceClientCopyEvent(s, HID_EVENT_TEMPERATURE, 0, 0);
        if (!ev) continue;
        double v = IOHIDEventGetFloatValue(ev, HID_EVENT_TEMPERATURE << 16);
        CFRelease((CFTypeRef)ev);
        if (!(v > 0 && v < 150)) continue;
        CFTypeRef name = IOHIDServiceClientCopyProperty(s, CFSTR("Product"));
        out[k].name[0] = 0;
        if (name) {
            if (CFGetTypeID(name) == CFStringGetTypeID())
                CFStringGetCString((CFStringRef)name, out[k].name, sizeof(out[k].name), kCFStringEncodingUTF8);
            CFRelease(name);
        }
        if (!out[k].name[0]) snprintf(out[k].name, sizeof(out[k].name), "Sensor %ld", (long)i + 1);
        out[k].value = v;
        k++;
    }
    return k;
}
