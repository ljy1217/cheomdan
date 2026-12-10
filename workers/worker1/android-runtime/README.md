# 첨단2-4 Android JNI runtime harness

This is a test harness for the existing `NativeBatch` JNI API. It does not change the SHA-256 implementation or integrate anything into mobile1.

## What it compares

The same deterministic record bytes and OpenSSL EVP SHA-256 implementation are passed through:

1. `digestOne(byte[])` once per record; the returned digests are copied into a flat result array.
2. `digestFixedBatch(directBuffer, count, width)` using one pre-packed direct buffer.
3. The same batch API after packing each trial into a reused direct buffer.

The first two represent JNI-call overhead when input is already packed. Mode 3 adds the per-trial input-pack cost so it cannot be hidden. Each output is byte-compared with the one-shot baseline outside the timed section.

The app runs guard cases for the empty SHA-256 vector, empty batches, null inputs, heap buffers, negative counts, zero width, insufficient capacity, output-size overflow, and null baseline input. It runs 5 warm-ups, then 15 trials per method and setting. Raw wall time and Android thread CPU time are reported in ns per batch; min, median, and max are retained. Battery level, battery temperature, and thermal status are start/end context only, not power measurements.

## Build

Requirements: Android SDK platform/build-tools 35.0.0, NDK 27.3.13750724, CMake 3.22.1, JDK 17, Gradle 8.10.2, curl, tar, and sha256sum.

From the repository root:

```sh
ANDROID_NDK_ROOT="$ANDROID_HOME/ndk/27.3.13750724" \
  bash workers/worker1/android-runtime/scripts/build-runtime-libs.sh
gradle --no-daemon -p workers/worker1/android-runtime :app:assembleDebug
```

The build script reuses the reviewed ARM64 NDK build and separately builds x86_64 for the CI emulator. It fetches OpenSSL 3.5.10 from its release URL and checks its pinned SHA-256 before compiling. The APK contains both `arm64-v8a` and `x86_64`; x86_64 is for the emulator only.

## Run on an Android phone

Install `app/build/outputs/apk/debug/app-debug.apk`, open **첨단 SHA 시험**, and tap **시험 시작**. The screen shows the environment and summary. Tap **결과 복사** to copy the summary. The app writes `att24-raw.csv`, `att24-summary.csv`, and `att24-result.txt` in its private files directory. It requests no runtime permissions and declares no network permission. A physical-device run must be reported separately from emulator results.

## CI emulator run

The `worker1-android-runtime.yml` workflow builds both ABIs, assembles the APK, boots an Android 35 x86_64 emulator, launches the activity in autorun mode, and requires the exact `ATT24_SUITE=PASS` log marker. It exports the APK, raw CSV, summary CSV and logcat as a workflow artifact. This is an emulator runtime test, not an ARM64 phone test.

## Boundaries

The harness measures runtime and thread CPU time. It does not measure joules, battery drain, thermal improvement, or handset performance from CI. Memory allocation/RSS, network, storage, Wi-Fi/cellular radio and sustained-background behavior are not measured. No adoption claim is made from emulator results.

OpenSSL 3.5.10 is Apache-2.0. Gradle 8.10.2 and AGP 8.8.2 are Apache-2.0. GitHub Actions and setup-android actions are external build dependencies; their exact license check is recorded in `LICENSES.md` before finalization. Their source is not vendored.
