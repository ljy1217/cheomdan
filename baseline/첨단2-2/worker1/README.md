# 첨단2-2 / worker1: native boundary and data movement prototype

## Status

This is a **host C prototype**, not a measured JNI optimization. It compares repeated per-record C API calls with batched C API calls, including a packed input buffer path. It establishes matching SHA-256 results and an initial host-side baseline for the core batching/data-layout choices.

The requested Android comparison—one JNI call per heap `byte[]` versus one JNI call over a direct `ByteBuffer`—was **not run**. This machine has no Android NDK, Android SDK/`adb`, CMake, standalone `javac`, JDK JNI headers, or Android ARM64 target. Consequently this package contains only an Android JNI/CMake scaffold; no JNI transition cost, Java heap copy, direct-buffer packing cost, Android CPU time, phone power, or thermal result is claimed. The host measurements must not be translated into a mobile battery or performance claim.

## Question and contract

For each independent record, compute standard SHA-256 and return exactly 32 bytes in input order. Every mode hashes the same bytes the same number of times; outputs are compared byte-for-byte after each trial against a per-record reference. Modes differ in C API call granularity, EVP context lifetime, and whether input bytes are packed into a contiguous buffer:

| Mode | C API calls per trial | Context policy | Input representation |
|---|---:|---|---|
| `one_per_record` | one per record | fresh EVP context per record | record pointers |
| `ptr_batch_fresh_context` | one per batch | fresh EVP context per record | record pointers |
| `ptr_batch_reuse_context` | one per batch | one context per batch | record pointers |
| `flat_batch_reuse` | one per batch | one context per batch | copied packed buffer and ranges |

The C API call count is a proxy for call-boundary granularity only; it is **not a JNI-call measurement**. `flat_batch_reuse` times a host `memcpy` of the input bytes before the hash call. It does not model Java allocation, `ByteBuffer`, `GetDirectBufferAddress`, or JNI range-array transfer costs.

## Toolchain and execution

Observed host: x86_64 Linux, GCC 14.2.0, OpenSSL 3.5.10, OpenJDK runtime 21.0.13.1. The host harness uses POSIX monotonic and process CPU clocks. It is not an ARM host.

From this directory run:

```sh
./run_host.sh
```

The script builds `libbatchcore.so` and `host_bench`, runs its self-test, then writes the unaggregated five-trial matrix to `results/raw_trials.csv`. It covers record lengths 32, 80, and 256 bytes and batch sizes 1, 4, 16, and 64. Each trial processes `floor(20000 / batch_size) * batch_size` records, so batch size 64 processes 19,968 records. CSV wall and CPU times are nanoseconds. `process_wall_ns` covers hashing/API calls; `copy_wall_ns` measures the packed-input copy; `total_wall_ns` includes both. `input_bytes_hashed` and `copy_bytes` are per trial.

`results/run.log` contains the last successful script output. Re-running the script overwrites the CSV with new measured trials. Timings are host-local, noisy microbenchmark observations; the five samples are not a statistical performance qualification.

## Results snapshot

Medians from the included `results/raw_trials.csv`, for batch size 64, are below. They are host C measurements only.

| Record bytes | Mode | C calls / trial | Context allocations | Process wall median (ms) | Copy bytes / trial | Copy time median (ms) | Outputs |
|---:|---|---:|---:|---:|---:|---:|---|
| 32 | one per record | 19,968 | 19,968 | 5.693 | 0 | 0 | equal |
| 32 | pointer batch, reuse | 312 | 312 | 5.136 | 0 | 0 | equal |
| 32 | packed batch, reuse | 312 | 312 | 4.790 | 638,976 | 0.054 | equal |
| 80 | one per record | 19,968 | 19,968 | 6.644 | 0 | 0 | equal |
| 80 | pointer batch, reuse | 312 | 312 | 6.513 | 0 | 0 | equal |
| 80 | packed batch, reuse | 312 | 312 | 6.153 | 1,597,440 | 0.046 | equal |
| 256 | one per record | 19,968 | 19,968 | 8.997 | 0 | 0 | equal |
| 256 | pointer batch, reuse | 312 | 312 | 7.881 | 0 | 0 | equal |
| 256 | packed batch, reuse | 312 | 312 | 8.136 | 5,111,808 | 0.106 | equal |

At batch size 64, host C batching reduces exported API invocations by 64x against the one-record C call path. That does not establish a 64x JNI improvement. Across the tested batch and record sizes, host timings vary by size/mode; packed copying did not beat the pointer batch consistently. The data therefore does not justify selecting a direct-buffer design for Android before measuring its Java-side preparation and JNI costs on target hardware.

## Correctness and failure handling

`host_bench --self-test` checks a fixed 32-byte SHA-256 vector, SHA-256 of empty input through one/pointer/flat APIs, byte-for-byte agreement across pointer and flat batch modes for 1/4/16/64 records, and rejection of an out-of-range flat-buffer record. The benchmark checks every trial's output equality and exits nonzero at the first mismatch. Included run output: `SELFTEST PASS: fixed vector, empty input, batch equivalence, invalid range rejection`.

No benchmark failure occurred. The Android scaffold itself was **not compiled**, so Android compile/link behavior remains unverified. In the scaffold, negative or out-of-capacity ranges raise `IllegalArgumentException`; batch output length is bounded by `INT_MAX / 32` before the signed JNI array-length calculation. It calls the shared C core rather than keeping a second digest implementation.

## Memory, calls, power, and thermal observations

- Host C function-call and EVP context allocation counts are recorded. At batch size 64, reuse modes allocate 312 contexts per trial versus 19,968 in per-record/fresh-context modes.
- Fixture input and output arrays are allocated outside the timed interval; the packed mode copies the full input each batch and reports those copy bytes/time. No host peak-RSS or allocator-profiler measurement was collected.
- Java object allocations, JNI temporary copies, GC pressure, Android process CPU, system call counts, storage, network, battery, and temperature were not measured.
- No GPU/NPU/SIMD path was introduced.

## Android NDK scaffold and next setup

`android/NativeBatch.java`, `android/native_batch_jni.c`, and `android/CMakeLists.txt` define the intended comparison APIs and use `src/batch_core.c` for the shared digest implementation. This scaffold is **unbuilt and untested**. It also needs an Android-compatible OpenSSL Crypto library/package supplied to CMake; Android NDK does not itself provide OpenSSL. A valid follow-up requires an installed NDK/SDK, a pinned Android OpenSSL dependency with its license and ABI artifacts, `javac` and JNI headers, and an ARM64 Android device or emulator. Then build both variants, warm up and interleave trials, validate every digest, measure Java packing/copy separately from native processing, count JNI transitions, record CPU/allocation/RSS, and repeat under controlled device thermal/power conditions. Only actual phone measurements can answer the mobile efficiency question.

## Dependency and license notes

The host core links the system OpenSSL Crypto library via `pkg-config`; it uses the OpenSSL EVP SHA-256 interface. OpenSSL 3.x is distributed under Apache License 2.0. No third-party source was copied into this prototype. The prototype source has no separate redistribution license grant; obtain project-owner approval before reuse outside this package. Record the exact Android OpenSSL version, ABI, source, and license when selecting the Android dependency.

## Files

- `src/batch_core.c`, `src/batch_core.h`: common SHA-256 functions and counters.
- `src/host_bench.c`: host correctness checks and benchmark matrix.
- `run_host.sh`: reproducible host build and run command.
- `results/raw_trials.csv`: raw observations, 240 data rows plus header.
- `results/run.log`: script output from the included run.
- `android/`: unbuilt JNI/CMake integration scaffold.
