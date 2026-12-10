#define _POSIX_C_SOURCE 200809L
#include <inttypes.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define ITERATIONS 50000u

static uint64_t now_ns(clockid_t id) {
    struct timespec t;
    if (clock_gettime(id, &t) != 0) return 0;
    return (uint64_t)t.tv_sec * 1000000000ULL + (uint64_t)t.tv_nsec;
}

static int run_case(size_t records, int staged, uint64_t *wall_ns,
                    uint64_t *cpu_ns, uint64_t *alloc_calls,
                    uint64_t *staged_bytes, uint64_t *copy_bytes) {
    const size_t bytes = records * 32u;
    uint8_t *source = malloc(bytes), *destination = malloc(bytes);
    if (source == NULL || destination == NULL) { free(source); free(destination); return 0; }
    for (size_t i = 0; i < bytes; ++i) source[i] = (uint8_t)(i * 19u + 5u);
    *alloc_calls = *staged_bytes = *copy_bytes = 0;
    const uint64_t w0 = now_ns(CLOCK_MONOTONIC), c0 = now_ns(CLOCK_PROCESS_CPUTIME_ID);
    for (uint32_t it = 0; it < ITERATIONS; ++it) {
        source[0] = (uint8_t)it;
        if (staged) {
            uint8_t *native_stage = malloc(bytes);
            if (native_stage == NULL) { free(source); free(destination); return 0; }
            ++*alloc_calls;
            memcpy(native_stage, source, bytes); /* stand-in for digest writes */
            *staged_bytes += bytes;
            memcpy(destination, native_stage, bytes); /* JNI SetByteArrayRegion copy */
            *copy_bytes += bytes;
            free(native_stage);
        } else {
            memcpy(destination, source, bytes); /* stand-in for digest writes into result view */
            *copy_bytes += bytes;
        }
    }
    *wall_ns = now_ns(CLOCK_MONOTONIC) - w0;
    *cpu_ns = now_ns(CLOCK_PROCESS_CPUTIME_ID) - c0;
    const int equal = memcmp(source, destination, bytes) == 0;
    free(source); free(destination);
    return equal;
}

int main(void) {
    const size_t counts[] = {1,4,16,64,256};
    puts("mode,batch_records,iterations,output_bytes,native_alloc_calls,stage_bytes,copy_bytes,wall_ns,cpu_ns,outputs_equal");
    for (size_t i = 0; i < sizeof(counts)/sizeof(counts[0]); ++i) {
        for (int staged = 0; staged <= 1; ++staged) {
            uint64_t wall=0,cpu=0,allocs=0,stage=0,copy=0;
            if (!run_case(counts[i], staged, &wall, &cpu, &allocs, &stage, &copy)) {
                fprintf(stderr, "FAIL output staging equality/allocation: batch=%zu staged=%d\n", counts[i], staged);
                return 1;
            }
            printf("%s,%zu,%u,%zu,%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",%" PRIu64 ",true\n",
                   staged ? "native_malloc_plus_region_copy" : "direct_destination_control",
                   counts[i], ITERATIONS, counts[i]*32u, allocs, stage, copy, wall, cpu);
        }
    }
    return 0;
}
