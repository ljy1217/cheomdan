#ifndef ATT23_STRIDE_BATCH_H
#define ATT23_STRIDE_BATCH_H

#include "batch_core.h"

#define ATT23_DIGEST_BYTES ATT2_SHA256_BYTES
#define ATT23_MAX_RECORD_INPUT_BYTES (16u * 1024u * 1024u)
#define ATT23_MAX_BATCH_INPUT_BYTES (16u * 1024u * 1024u)
#define ATT23_MAX_BATCH_OUTPUT_BYTES (16u * 1024u * 1024u)

/* Candidate: fixed-width packed records; one API call and context per batch. */
int att23_digest_fixed_batch(const uint8_t *input, size_t record_count,
                             size_t record_bytes, uint8_t *outputs,
                             att2_stats *stats);

/* Shared preflight used by the host core and JNI boundary before allocation. */
int att23_batch_sizes_valid(size_t record_count, size_t record_bytes,
                            size_t *input_bytes, size_t *output_bytes);

#endif
