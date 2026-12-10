#define _POSIX_C_SOURCE 200809L
#include "batch_core.h"

#include <inttypes.h>
#include <openssl/sha.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define TARGET_RECORDS 20000u
#define TRIALS 5

typedef struct {
    uint8_t **records;
    const uint8_t **record_ptrs;
    size_t *lengths;
    size_t *offsets;
    uint8_t *flat;
    uint8_t *outputs;
    size_t count;
    size_t length;
    size_t total_bytes;
} fixture;

static uint64_t ns(clockid_t clock_id) {
    struct timespec t;
    if (clock_gettime(clock_id, &t) != 0) return 0;
    return (uint64_t)t.tv_sec * 1000000000ULL + (uint64_t)t.tv_nsec;
}

static int make_fixture(fixture *f, size_t count, size_t length) {
    memset(f, 0, sizeof(*f));
    f->count = count; f->length = length;
    f->total_bytes = count * length;
    f->records = calloc(count, sizeof(*f->records));
    f->record_ptrs = calloc(count, sizeof(*f->record_ptrs));
    f->lengths = calloc(count, sizeof(*f->lengths));
    f->offsets = calloc(count, sizeof(*f->offsets));
    f->flat = malloc(f->total_bytes ? f->total_bytes : 1);
    f->outputs = malloc(count * ATT2_SHA256_BYTES);
    if (!f->records || !f->record_ptrs || !f->lengths || !f->offsets ||
        !f->flat || !f->outputs) return 0;
    for (size_t r = 0; r < count; r++) {
        f->records[r] = malloc(length ? length : 1);
        if (!f->records[r]) return 0;
        for (size_t b = 0; b < length; b++)
            f->records[r][b] = (uint8_t)(r * 31u + b * 17u + 11u);
        f->record_ptrs[r] = f->records[r];
        f->lengths[r] = length;
        f->offsets[r] = r * length;
        memcpy(f->flat + r * length, f->records[r], length);
    }
    return 1;
}

static void free_fixture(fixture *f) {
    if (f->records) for (size_t r = 0; r < f->count; r++) free(f->records[r]);
    free(f->records); free(f->record_ptrs); free(f->lengths);
    free(f->offsets); free(f->flat); free(f->outputs);
    memset(f, 0, sizeof(*f));
}

static int compare_outputs(const uint8_t *a, const uint8_t *b, size_t n) {
    return memcmp(a, b, n * ATT2_SHA256_BYTES) == 0;
}

static int run_records(fixture *f, const char *mode, size_t batches,
                       uint64_t *wall_total, uint64_t *cpu_total,
                       uint64_t *process_wall, uint64_t *pack_wall,
                       uint64_t *api_calls, att2_stats *stats) {
    memset(stats, 0, sizeof(*stats));
    *wall_total = *cpu_total = *process_wall = *pack_wall = *api_calls = 0;
    uint8_t *reference = malloc(f->count * ATT2_SHA256_BYTES);
    uint8_t *actual = malloc(f->count * ATT2_SHA256_BYTES);
    if (!reference || !actual) { free(reference); free(actual); return 0; }
    for (size_t i = 0; i < f->count; i++)
        if (!att2_sha256_one(f->records[i], f->length, reference + i * ATT2_SHA256_BYTES, NULL)) {
            free(reference); free(actual); return 0;
        }

    uint64_t w0 = ns(CLOCK_MONOTONIC), c0 = ns(CLOCK_PROCESS_CPUTIME_ID);
    for (size_t batch = 0; batch < batches; batch++) {
        uint64_t p0 = ns(CLOCK_MONOTONIC);
        if (strcmp(mode, "flat_batch_reuse") == 0) {
            for (size_t i = 0; i < f->count; i++)
                memcpy(f->flat + i * f->length, f->records[i], f->length);
            *pack_wall += ns(CLOCK_MONOTONIC) - p0;
        }
        uint64_t h0 = ns(CLOCK_MONOTONIC);
        int ok = 1;
        if (strcmp(mode, "one_per_record") == 0) {
            for (size_t i = 0; i < f->count && ok; i++) {
                (*api_calls)++;
                ok = att2_sha256_one(f->records[i], f->length,
                                     actual + i * ATT2_SHA256_BYTES, stats);
            }
        } else if (strcmp(mode, "ptr_batch_fresh_context") == 0) {
            (*api_calls)++;
            ok = att2_sha256_batch_pointers(f->record_ptrs, f->lengths,
                                             f->count, actual, 0, stats);
        } else if (strcmp(mode, "ptr_batch_reuse_context") == 0) {
            (*api_calls)++;
            ok = att2_sha256_batch_pointers(f->record_ptrs, f->lengths,
                                             f->count, actual, 1, stats);
        } else if (strcmp(mode, "flat_batch_reuse") == 0) {
            (*api_calls)++;
            ok = att2_sha256_batch_flat(f->flat, f->total_bytes,
                                        f->offsets, f->lengths,
                                        f->count, actual, stats);
        } else {
            ok = 0;
        }
        *process_wall += ns(CLOCK_MONOTONIC) - h0;
        if (!ok || !compare_outputs(reference, actual, f->count)) {
            free(reference); free(actual); return 0;
        }
    }
    *wall_total = ns(CLOCK_MONOTONIC) - w0;
    *cpu_total = ns(CLOCK_PROCESS_CPUTIME_ID) - c0;
    free(reference); free(actual);
    return 1;
}

static int self_test(void) {
    const uint8_t sample[32] = {
        11,28,45,62,79,96,113,130,147,164,181,198,215,232,249,10,
        27,44,61,78,95,112,129,146,163,180,197,214,231,248,9,26
    };
    static const uint8_t expected[32] = {
        0x34,0x9e,0x18,0x58,0xd7,0x3b,0xb4,0x74,
        0x93,0x54,0x81,0x94,0x17,0xf8,0xc8,0x16,
        0x9e,0x37,0xc1,0x59,0x66,0xe8,0x36,0xcc,
        0x2e,0x35,0x54,0x53,0x2a,0xe8,0xa7,0x2e
    };
    uint8_t out[32];
    if (!att2_sha256_one(sample, sizeof(sample), out, NULL) ||
        memcmp(out, expected, 32) != 0) {
        fprintf(stderr, "SELFTEST FAIL: fixed 32-byte vector\n"); return 0;
    }
    static const uint8_t empty_sha256[32] = {
        0xe3,0xb0,0xc4,0x42,0x98,0xfc,0x1c,0x14,
        0x9a,0xfb,0xf4,0xc8,0x99,0x6f,0xb9,0x24,
        0x27,0xae,0x41,0xe4,0x64,0x9b,0x93,0x4c,
        0xa4,0x95,0x99,0x1b,0x78,0x52,0xb8,0x55
    };
    uint8_t empty_digest[ATT2_SHA256_BYTES];
    const uint8_t *empty_record[1] = {NULL};
    const size_t empty_length[1] = {0}, zero_offset[1] = {0};
    if (!att2_sha256_one(NULL, 0, empty_digest, NULL) ||
        memcmp(empty_digest, empty_sha256, sizeof(empty_sha256)) != 0 ||
        !att2_sha256_batch_pointers(empty_record, empty_length, 1, empty_digest, 1, NULL) ||
        memcmp(empty_digest, empty_sha256, sizeof(empty_sha256)) != 0 ||
        !att2_sha256_batch_flat(NULL, 0, zero_offset, empty_length, 1, empty_digest, NULL) ||
        memcmp(empty_digest, empty_sha256, sizeof(empty_sha256)) != 0) {
        fprintf(stderr, "SELFTEST FAIL: empty input handling\n"); return 0;
    }
    for (size_t count_i = 0; count_i < 4; count_i++) {
        const size_t counts[] = {1,4,16,64};
        fixture f;
        if (!make_fixture(&f, counts[count_i], 80)) {
            fprintf(stderr, "SELFTEST FAIL: allocation\n"); return 0;
        }
        uint8_t *a = malloc(f.count * 32), *b = malloc(f.count * 32), *c = malloc(f.count * 32);
        int ok = a && b && c &&
            att2_sha256_batch_pointers(f.record_ptrs, f.lengths, f.count, a, 0, NULL) &&
            att2_sha256_batch_pointers(f.record_ptrs, f.lengths, f.count, b, 1, NULL) &&
            att2_sha256_batch_flat(f.flat, f.total_bytes, f.offsets, f.lengths, f.count, c, NULL) &&
            compare_outputs(a,b,f.count) && compare_outputs(a,c,f.count);
        free(a); free(b); free(c); free_fixture(&f);
        if (!ok) { fprintf(stderr, "SELFTEST FAIL: batch count %zu\n", counts[count_i]); return 0; }
    }
    {
        const uint8_t byte = 7;
        const size_t invalid_offset[] = {2}, invalid_length[] = {1};
        uint8_t digest[ATT2_SHA256_BYTES];
        if (att2_sha256_batch_flat(&byte, 1, invalid_offset, invalid_length, 1, digest, NULL)) {
            fprintf(stderr, "SELFTEST FAIL: invalid range was accepted\n"); return 0;
        }
    }
    puts("SELFTEST PASS: fixed vector, empty input, batch equivalence, invalid range rejection");
    return 1;
}

int main(int argc, char **argv) {
    if (argc > 1 && strcmp(argv[1], "--self-test") == 0) return self_test() ? 0 : 1;
    puts("mode,record_bytes,batch_records,trial,records_processed,c_api_calls,context_allocations,input_bytes_hashed,copy_bytes,copy_wall_ns,process_wall_ns,total_wall_ns,total_cpu_ns,outputs_equal");
    const char *modes[] = {"one_per_record", "ptr_batch_fresh_context", "ptr_batch_reuse_context", "flat_batch_reuse"};
    const size_t lengths[] = {32,80,256};
    const size_t counts[] = {1,4,16,64};
    for (size_t li=0; li<3; li++) for (size_t ci=0; ci<4; ci++) {
        fixture f;
        if (!make_fixture(&f, counts[ci], lengths[li])) { fprintf(stderr,"fixture allocation failed\n"); return 2; }
        const size_t batches = TARGET_RECORDS / counts[ci];
        for (size_t mi=0; mi<4; mi++) {
            for (int trial=1; trial<=TRIALS; trial++) {
                uint64_t wall=0,cpu=0,proc=0,pack=0,calls=0; att2_stats stats={0};
                if (!run_records(&f,modes[mi],batches,&wall,&cpu,&proc,&pack,&calls,&stats)) {
                    fprintf(stderr,"FAIL mode=%s len=%zu count=%zu trial=%d\n",modes[mi],lengths[li],counts[ci],trial);
                    free_fixture(&f); return 3;
                }
                const uint64_t records=(uint64_t)batches*counts[ci];
                const uint64_t copy_bytes=strcmp(modes[mi],"flat_batch_reuse")==0 ? records*lengths[li] : 0;
                printf("%s,%zu,%zu,%d,%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",true\n",
                       modes[mi],lengths[li],counts[ci],trial,records,calls,stats.context_allocations,
                       stats.input_bytes_hashed,copy_bytes,pack,proc,wall,cpu);
                fflush(stdout);
            }
        }
        free_fixture(&f);
    }
    return 0;
}
