#include "stride_batch.h"

#include <openssl/evp.h>
#include <stdint.h>

static int digest_record(EVP_MD_CTX *ctx, const uint8_t *input, size_t length,
                         uint8_t output[ATT23_DIGEST_BYTES]) {
    unsigned int output_length = 0;
    return EVP_DigestInit_ex2(ctx, EVP_sha256(), NULL) == 1 &&
           EVP_DigestUpdate(ctx, input, length) == 1 &&
           EVP_DigestFinal_ex(ctx, output, &output_length) == 1 &&
           output_length == ATT23_DIGEST_BYTES;
}

int att23_digest_one(const uint8_t *input, size_t input_bytes,
                     uint8_t output[ATT23_DIGEST_BYTES], att23_stats *stats) {
    if ((!input && input_bytes != 0) || !output) return 0;
    EVP_MD_CTX *ctx = EVP_MD_CTX_new();
    if (!ctx) return 0;
    if (stats) {
        stats->context_allocations++;
        stats->input_bytes_hashed += input_bytes;
    }
    const int ok = digest_record(ctx, input, input_bytes, output);
    EVP_MD_CTX_free(ctx);
    return ok;
}

int att23_digest_fixed_batch(const uint8_t *input, size_t record_count,
                             size_t record_bytes, uint8_t *outputs,
                             att23_stats *stats) {
    if (record_count == 0) return 1;
    if (!input || !outputs || record_bytes == 0 ||
        record_count > SIZE_MAX / record_bytes ||
        record_count > SIZE_MAX / ATT23_DIGEST_BYTES) return 0;

    EVP_MD_CTX *ctx = EVP_MD_CTX_new();
    if (!ctx) return 0;
    if (stats) {
        stats->context_allocations++;
        stats->input_bytes_hashed += record_count * record_bytes;
    }

    int ok = 1;
    for (size_t i = 0; i < record_count && ok; ++i) {
        ok = digest_record(ctx, input + i * record_bytes, record_bytes,
                           outputs + i * ATT23_DIGEST_BYTES);
    }
    EVP_MD_CTX_free(ctx);
    return ok;
}
