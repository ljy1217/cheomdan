#define _POSIX_C_SOURCE 200809L
#include "stride_batch.h"

#include <inttypes.h>
#include <openssl/sha.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define RECORDS 20480u
#define TRIALS 9

static uint64_t now_ns(clockid_t id) {
    struct timespec t;
    if (clock_gettime(id, &t) != 0) return 0;
    return (uint64_t)t.tv_sec * 1000000000ULL + (uint64_t)t.tv_nsec;
}

static int self_test(void) {
    static const uint8_t empty_sha256[32] = {
        0xe3,0xb0,0xc4,0x42,0x98,0xfc,0x1c,0x14,0x9a,0xfb,0xf4,0xc8,0x99,0x6f,0xb9,0x24,
        0x27,0xae,0x41,0xe4,0x64,0x9b,0x93,0x4c,0xa4,0x95,0x99,0x1b,0x78,0x52,0xb8,0x55
    };
    uint8_t d[ATT23_DIGEST_BYTES];
    if (!att2_sha256_one(NULL, 0, d, NULL) || memcmp(d, empty_sha256, 32) != 0) {
        fprintf(stderr, "FAIL: empty input baseline vector\n"); return 0;
    }
    if (!att23_digest_fixed_batch(NULL, 0, 32, NULL, NULL)) {
        fprintf(stderr, "FAIL: empty batch should succeed\n"); return 0;
    }
    size_t in_bytes = 0, out_bytes = 0;
    if (!att23_batch_sizes_valid(1, ATT23_MAX_BATCH_INPUT_BYTES, &in_bytes, &out_bytes) ||
        in_bytes != ATT23_MAX_BATCH_INPUT_BYTES || out_bytes != ATT23_DIGEST_BYTES ||
        !att23_batch_sizes_valid(ATT23_MAX_BATCH_OUTPUT_BYTES / ATT23_DIGEST_BYTES,
                                 1, &in_bytes, &out_bytes) ||
        out_bytes != ATT23_MAX_BATCH_OUTPUT_BYTES ||
        att23_batch_sizes_valid(ATT23_MAX_BATCH_OUTPUT_BYTES / ATT23_DIGEST_BYTES + 1,
                                1, NULL, NULL) ||
        att23_batch_sizes_valid(1, ATT23_MAX_BATCH_INPUT_BYTES + 1, NULL, NULL) ||
        att23_batch_sizes_valid(SIZE_MAX, 2, NULL, NULL)) {
        fprintf(stderr, "FAIL: batch input/output byte preflight boundaries\n"); return 0;
    }
    uint8_t input[2 * 32], outputs[2 * 32], ref[2 * 32];
    for (size_t i = 0; i < sizeof(input); ++i) input[i] = (uint8_t)(i * 7u + 3u);
    for (size_t i = 0; i < 2; ++i)
        if (!att2_sha256_one(input + i * 32, 32, ref + i * 32, NULL)) return 0;
    if (!att23_digest_fixed_batch(input, 2, 32, outputs, NULL) ||
        memcmp(outputs, ref, sizeof(ref)) != 0) {
        fprintf(stderr, "FAIL: 2-record equality\n"); return 0;
    }
    if (att23_digest_fixed_batch(NULL, 1, 32, outputs, NULL) ||
        att23_digest_fixed_batch(input, 1, 0, outputs, NULL) ||
        att23_digest_fixed_batch(input, SIZE_MAX, 32, outputs, NULL) ||
        att23_digest_fixed_batch(input, 1, 32, NULL, NULL)) {
        fprintf(stderr, "FAIL: invalid batch arguments accepted\n"); return 0;
    }
    puts("SELFTEST PASS empty vector, zero batch, equality, null/stride/overflow/output rejection");
    return 1;
}

static int run_trial(size_t n, size_t len, size_t batch, int candidate,
                     const uint8_t *input, const uint8_t *expected,
                     uint8_t *actual, uint64_t *wall, uint64_t *cpu,
                     uint64_t *api_calls, att2_stats *stats) {
    memset(stats, 0, sizeof(*stats));
    *api_calls = 0;
    const uint64_t w0 = now_ns(CLOCK_MONOTONIC);
    const uint64_t c0 = now_ns(CLOCK_PROCESS_CPUTIME_ID);
    int ok = 1;
    if (!candidate) {
        for (size_t i = 0; i < n && ok; ++i) {
            ++*api_calls;
            ok = att2_sha256_one(input + i * len, len,
                                 actual + i * ATT23_DIGEST_BYTES, stats);
        }
    } else {
        for (size_t i = 0; i < n && ok; i += batch) {
            ++*api_calls;
            ok = att23_digest_fixed_batch(input + i * len, batch, len,
                                          actual + i * ATT23_DIGEST_BYTES, stats);
        }
    }
    *wall = now_ns(CLOCK_MONOTONIC) - w0;
    *cpu = now_ns(CLOCK_PROCESS_CPUTIME_ID) - c0;
    return ok && memcmp(expected, actual, n * ATT23_DIGEST_BYTES) == 0;
}

int main(int argc, char **argv) {
    if (argc == 2 && strcmp(argv[1], "--self-test") == 0) return self_test() ? 0 : 1;
    const size_t lengths[] = {32, 80, 256};
    const size_t batches[] = {1, 4, 16, 64, 256};
    puts("mode,record_bytes,batch_records,trial,records,c_api_calls,context_allocations,input_bytes_hashed,input_copy_bytes,wall_ns,cpu_ns,outputs_equal");
    for (size_t li = 0; li < sizeof(lengths)/sizeof(lengths[0]); ++li) {
        const size_t len = lengths[li], n = RECORDS;
        uint8_t *input = malloc(n * len), *expected = malloc(n * 32), *actual = malloc(n * 32);
        if (!input || !expected || !actual) { fprintf(stderr, "FAIL: fixture allocation\n"); return 2; }
        for (size_t r = 0; r < n; ++r)
            for (size_t b = 0; b < len; ++b) input[r * len + b] = (uint8_t)(r * 31u + b * 17u + 11u);
        for (size_t r = 0; r < n; ++r)
            if (!att2_sha256_one(input + r * len, len, expected + r * 32, NULL)) {
                fprintf(stderr, "FAIL: reference generation\n"); return 3;
            }
        for (size_t bi = 0; bi < sizeof(batches)/sizeof(batches[0]); ++bi) {
            const size_t batch = batches[bi];
            for (int trial = 1; trial <= TRIALS; ++trial) {
                /* Pair runs and alternate order to reduce systematic warmup/order bias. */
                const int first_mode = trial % 2 == 1 ? 0 : 1;
                for (int pair = 0; pair < 2; ++pair) {
                    const int candidate = first_mode ^ pair;
                    const char *mode = candidate ? "fixed_batch" : "per_record_baseline";
                    uint64_t wall=0,cpu=0,calls=0; att2_stats stats={0};
                    if (!run_trial(n,len,batch,candidate,input,expected,actual,&wall,&cpu,&calls,&stats)) {
                        fprintf(stderr,"FAIL: mode=%s len=%zu batch=%zu trial=%d output mismatch or digest failure\n",mode,len,batch,trial);
                        free(input); free(expected); free(actual); return 4;
                    }
                    printf("%s,%zu,%zu,%d,%zu,%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",true\n",
                           mode,len,batch,trial,n,calls,stats.context_allocations,
                           stats.input_bytes_hashed,(uint64_t)0,wall,cpu);
                }
            }
        }
        free(input); free(expected); free(actual);
    }
    return 0;
}
