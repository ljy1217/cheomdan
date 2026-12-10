#include "batch_core.h"

#include <openssl/evp.h>
#include <string.h>

#if defined(__GNUC__)
#define ATT2_API __attribute__((visibility("default"), noinline))
#else
#define ATT2_API
#endif

static int digest_with_context(EVP_MD_CTX *ctx, const uint8_t *data,
                               size_t length,
                               uint8_t output[ATT2_SHA256_BYTES]) {
    static const uint8_t empty_input = 0;
    if (!data && length == 0) data = &empty_input;
    if (!ctx || !data || !output) return 0;
    unsigned int output_length = 0;
    return EVP_DigestInit_ex2(ctx, EVP_sha256(), NULL) == 1 &&
           EVP_DigestUpdate(ctx, data, length) == 1 &&
           EVP_DigestFinal_ex(ctx, output, &output_length) == 1 &&
           output_length == ATT2_SHA256_BYTES;
}

ATT2_API int att2_sha256_one(const uint8_t *data, size_t length,
                             uint8_t output[ATT2_SHA256_BYTES],
                             att2_stats *stats) {
    if ((!data && length != 0) || !output) return 0;
    EVP_MD_CTX *ctx = EVP_MD_CTX_new();
    if (!ctx) return 0;
    if (stats) {
        stats->context_allocations++;
        stats->input_bytes_hashed += length;
    }
    const int ok = digest_with_context(ctx, data, length, output);
    EVP_MD_CTX_free(ctx);
    return ok;
}

ATT2_API int att2_sha256_batch_pointers(const uint8_t *const *records,
                                        const size_t *lengths, size_t count,
                                        uint8_t *outputs, int reuse_context,
                                        att2_stats *stats) {
    if ((!records && count) || (!lengths && count) || (!outputs && count)) return 0;
    EVP_MD_CTX *ctx = NULL;
    if (reuse_context && count) {
        ctx = EVP_MD_CTX_new();
        if (!ctx) return 0;
        if (stats) stats->context_allocations++;
    }

    int ok = 1;
    for (size_t i = 0; i < count && ok; i++) {
        if (!records[i] && lengths[i] != 0) { ok = 0; break; }
        if (!reuse_context) {
            ctx = EVP_MD_CTX_new();
            if (!ctx) { ok = 0; break; }
            if (stats) stats->context_allocations++;
        }
        if (stats) stats->input_bytes_hashed += lengths[i];
        ok = digest_with_context(ctx, records[i], lengths[i],
                                 outputs + i * ATT2_SHA256_BYTES);
        if (!reuse_context) {
            EVP_MD_CTX_free(ctx);
            ctx = NULL;
        }
    }
    EVP_MD_CTX_free(ctx);
    return ok;
}

ATT2_API int att2_sha256_batch_flat(const uint8_t *data, size_t data_length,
                                    const size_t *offsets,
                                    const size_t *lengths, size_t count,
                                    uint8_t *outputs, att2_stats *stats) {
    if ((!data && data_length) || (!offsets && count) ||
        (!lengths && count) || (!outputs && count)) return 0;
    EVP_MD_CTX *ctx = NULL;
    if (count) {
        ctx = EVP_MD_CTX_new();
        if (!ctx) return 0;
        if (stats) stats->context_allocations++;
    }
    int ok = 1;
    for (size_t i = 0; i < count && ok; i++) {
        if (offsets[i] > data_length || lengths[i] > data_length - offsets[i]) {
            ok = 0;
            break;
        }
        if (stats) stats->input_bytes_hashed += lengths[i];
        const uint8_t *record = data ? data + offsets[i] : NULL;
        ok = digest_with_context(ctx, record, lengths[i],
                                 outputs + i * ATT2_SHA256_BYTES);
    }
    EVP_MD_CTX_free(ctx);
    return ok;
}
