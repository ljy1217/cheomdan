# 첨단2 Android JNI benchmark harness

This Android project is a research and measurement harness. It is not a user-facing verification product. Its current call path is `BenchmarkActivity` → `BenchmarkSuite` → `BenchmarkOperations` → `NativeBatch` → JNI/C fixed-stride hashing. `BenchmarkStatistics`, `DeviceTelemetry`, and `BenchmarkResultStore` respectively summarize samples, collect process/device readings, and save private CSV/report files.

The app compares the one-call-per-record reference with the direct-buffer batch path on identical records. It records the detected Android environment in the output. Emulator results, physical-device results, host results, and NDK cross-builds are separate evidence. An APK build alone proves neither app runtime nor phone performance, thermal behavior, or power savings.

## Build and retained evidence

- `scripts/build-runtime-libs.sh` builds the JNI library for `arm64-v8a` and `x86_64` through the repository's pinned shared Android build helper.
- `:app:assembleDebug` packages those libraries into the debug benchmark APK.
- The workflow preserves the APK and checksum before the optional emulator step. The known KVM failure from the 첨단2-10 run is not retried on the 첨단2-11 cleanup branch.
- A successful native build, ABI check, or APK assembly is recorded separately from an emulator run. Physical-device, thermal, and battery measurements require their own successful execution and are not inferred from CI.

## Output contract

The app uses Android version code `11` / version name `2.11.0`, emits `ATT211_SUITE=PASS` or `ATT211_SUITE=FAIL`, logs with the `Att211Bench` tag, and stores `att211-result.txt`, `att211-raw.csv`, and `att211-summary.csv` in app-private storage. The emulator script uses the same tag, markers, and file names when an emulator run is enabled.

## Prior run status

첨단2-10 Android workflow run `48558415147` built an arm64-v8a/x86_64 debug APK from source commit `91e36a3bf7522d6ef8fe7e76e7f752614aa8024c`. The APK was preserved. Emulator execution was skipped, and no physical-device, thermal, or battery test was performed. The 첨단2-11 cleanup build status is recorded in its submission report after CI completes.
