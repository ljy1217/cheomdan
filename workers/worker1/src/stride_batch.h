#ifndef ATT23_STRIDE_BATCH_H
#define ATT23_STRIDE_BATCH_H

#include "batch_core.h"

#define ATT23_DIGEST_BYTES ATT2_SHA256_BYTES

/* Candidate: fixed-width packed records; one API call and context per batch. */
int att23_digest_fixed_batch(const uint8_t *input, size_t record_count,
                             size_t record_bytes, uint8_t *outputs,
                             att2_stats *stats);

#endif
