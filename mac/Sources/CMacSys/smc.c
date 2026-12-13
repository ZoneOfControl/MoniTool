// SMC keys through the AppleSMC user client: enumerate every key once, read temperatures and power.
#include "CMacSys.h"

#include <IOKit/IOKitLib.h>
#include <string.h>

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

