#ifndef ATT2_BATCH_CORE_H
#define ATT2_BATCH_CORE_H

#include <stddef.h>
#include <stdint.h>

#define ATT2_SHA256_BYTES 32

typedef struct {
    uint64_t context_allocations;
    uint64_t input_bytes_hashed;
} att2_stats;

int att2_sha256_one(const uint8_t *data, size_t length,
                    uint8_t output[ATT2_SHA256_BYTES], att2_stats *stats);

int att2_sha256_batch_pointers(const uint8_t *const *records,
                               const size_t *lengths, size_t count,
                               uint8_t *outputs, int reuse_context,
                               att2_stats *stats);

int att2_sha256_batch_flat(const uint8_t *data, size_t data_length,
                           const size_t *offsets, const size_t *lengths,
                           size_t count, uint8_t *outputs,
                           att2_stats *stats);

#endif
