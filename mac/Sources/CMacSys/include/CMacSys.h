// Low-level macOS readers for the MoniTool agent. Every function fails soft: a negative return or 0 items.
#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* ---------------------------------------------------------------- CPU, memory, uptime */

/** Per-core cumulative ticks. Returns the number of cores written (≤ max). */
int mt_cpu_ticks(uint64_t *busy, uint64_t *total, int max);
/** "Apple M2", "Intel(R) Core(TM) i7-…". */
int mt_cpu_name(char *out, int len);
/** Like Activity Monitor's "Memory Used": app memory + wired + compressed. */
int mt_mem(uint64_t *used, uint64_t *total);
/** Seconds since boot. */
int64_t mt_uptime(void);
/** "15.2 (24C101)". */
int mt_os_version(char *out, int len);

/* ---------------------------------------------------------------- processes */

typedef struct {
    int32_t pid;
    char name[64];
    uint64_t cpu_ns;   /* user + system time, nanoseconds */
    uint64_t mem;      /* resident bytes */
    int ok;            /* 0: the process belongs to another user, only its name is known */
} mt_proc_t;

/** All processes; returns the count written. */
int mt_procs(mt_proc_t *out, int max);
/** Number of processes (all users). */
int mt_proc_count(void);

/* ---------------------------------------------------------------- network */

/** Cumulative bytes of the physical interfaces (en*). 0 on success. */
int mt_net_bytes(uint64_t *rx, uint64_t *tx);

/* ---------------------------------------------------------------- disks */

typedef struct {
    char name[96];
    char bsd[32];
    uint64_t read, write;  /* cumulative bytes */
    int internal;
} mt_disk_t;

int mt_disks(mt_disk_t *out, int max);

/* ---------------------------------------------------------------- GPU */

typedef struct {
    char name[96];
    double util;      /* % or -1 */
    double mem_used;  /* bytes or -1 */
    int cores;
} mt_gpu_t;

int mt_gpus(mt_gpu_t *out, int max);

/* ---------------------------------------------------------------- battery */

typedef struct {
    double percent;
    int plugged;
    int charging;
    double watts;     /* positive = charging, negative = discharging; 0 if unknown */
    double temp;      /* °C or -1000 */
    int cycles;       /* -1 if unknown */
    double health;    /* % of design capacity or -1 */
} mt_battery_t;

/** 0 on success, -1 when the Mac has no battery. */
int mt_battery(mt_battery_t *out);

/* ---------------------------------------------------------------- SMC */

int mt_smc_open(void);
/** Value of a key as a number; 0 on success. */
int mt_smc_read(const char *key, double *out);
int mt_smc_key_count(void);
/** Key name (4 chars + NUL) and type (4 chars + NUL) at index; 0 on success. */
int mt_smc_key_at(int index, char *key, char *type);

/* ---------------------------------------------------------------- HID temperature sensors (Apple Silicon) */

typedef struct {
    char name[64];
    double value;
} mt_temp_t;

int mt_hid_temps(mt_temp_t *out, int max);

/* ---------------------------------------------------------------- IOReport: power and clocks (Apple Silicon) */

typedef struct {
    double cpu_w, gpu_w, ane_w, dram_w;  /* -1 if unknown */
    double ecpu_mhz, pcpu_mhz;           /* average active clock per cluster, 0 if idle/unknown */
    double cpu_mhz;                      /* average over busy cores, 0 if unknown */
} mt_power_t;

/** First call primes the counters; later calls return the averages since the previous call. 0 on success. */
int mt_power(mt_power_t *out);

/* ---------------------------------------------------------------- audio */

/** Master volume 0…1 and mute of the default output; 0 on success. */
int mt_volume_get(float *vol, int *mute);
int mt_volume_set(float vol);
int mt_mute_set(int mute);

/* ---------------------------------------------------------------- session */

/** Locks the screen at once (loginwindow's private call); 0 on success. */
int mt_lock_screen(void);

#ifdef __cplusplus
}
#endif
