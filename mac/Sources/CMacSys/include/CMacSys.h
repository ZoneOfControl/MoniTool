// Readers the Swift side can't reach comfortably: every SMC key (temperatures, system power)
// and Apple Silicon power and clocks from the private libIOReport. Every function fails soft.
#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* ---------------------------------------------------------------- SMC */

int mt_smc_open(void);
/** Value of a key as a number (flt, ui8/16/32, fpXY, spXY); 0 on success. */
int mt_smc_read(const char *key, double *out);
int mt_smc_key_count(void);
/** Key name (4 chars + NUL) and type (4 chars + NUL) at index; 0 on success. */
int mt_smc_key_at(int index, char *key, char *type);

/* ---------------------------------------------------------------- IOReport: power and clocks (Apple Silicon) */

typedef struct {
    double cpu_w, gpu_w, ane_w, dram_w;  /* -1 if unknown */
    double ecpu_mhz, pcpu_mhz;           /* average active clock per cluster, 0 if idle/unknown */
    double cpu_mhz;                      /* average over busy cores, 0 if unknown */
} mt_power_t;

/** First call primes the counters; later calls return the averages since the previous call. 0 on success. */
int mt_power(mt_power_t *out);

#ifdef __cplusplus
}
#endif
