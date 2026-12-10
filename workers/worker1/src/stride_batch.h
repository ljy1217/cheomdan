#ifndef ATT23_STRIDE_BATCH_H
#define ATT23_STRIDE_BATCH_H

#include <stddef.h>
#include <stdint.h>

#define ATT23_DIGEST_BYTES 32u

typedef struct {
    uint64_t context_allocations;
    uint64_t input_bytes_hashed;
    uint64_t input_copy_bytes;
} att23_stats;

/* Baseline shape: caller makes one C API call for each record. */
int att23_digest_one(const uint8_t *input, size_t input_bytes,
                     uint8_t output[ATT23_DIGEST_BYTES], att23_stats *stats);

/* Candidate: fixed-width packed records; one API call and context per batch. */
int att23_digest_fixed_batch(const uint8_t *input, size_t record_count,
                             size_t record_bytes, uint8_t *outputs,
                             att23_stats *stats);

#endif
