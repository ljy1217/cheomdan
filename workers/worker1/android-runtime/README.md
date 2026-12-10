# 첨단2-5 Android runtime reliability harness

This work continues the 첨단2-4 test harness without changing the SHA-256 algorithm or integrating into mobile1.

## One-run reliability changes

- The workflow preserves the APK as an artifact immediately after successful assembly, then checks the upload artifact ID before the emulator step.
- Emulator execution has one attempt and no workflow-dispatch trigger. A successful APK-artifact upload is required before it can start.
- The job is capped at 30 minutes; the emulator step is capped at 18 minutes.
- SDK package installation fails visibly on a nonzero `sdkmanager` exit; no `|| true` masks license or package errors. The pinned setup action accepts SDK licenses.
- Device discovery, boot polling, APK install, activity start, suite polling and result export each have bounded timeouts.
- An `if: always()` upload retains the APK, emulator stdout/stderr, ADB device state, full logcat, suite logcat, per-command exit codes, and overall exit status even after emulator failure or timeout.
- The separately uploaded APK artifact is the gate before the single emulator attempt.

## Interpret results

Only `ATT24_SUITE=PASS` from the emulator activity with exit status 0 counts as an emulator pass. APK compile and ABI cross-compilation alone are not emulator execution. The emulator is x86_64 and is not a physical ARM64 phone. Physical-device execution and power/thermal testing remain separate.

## Reproduce locally

From repository root, after the Android SDK/NDK/CMake/Gradle packages listed in `LICENSES.md` are installed:

```sh
ANDROID_NDK_ROOT="$ANDROID_HOME/ndk/27.3.13750724" bash workers/worker1/android-runtime/scripts/build-runtime-libs.sh
gradle --no-daemon -p workers/worker1/android-runtime :app:assembleDebug
bash workers/worker1/android-runtime/scripts/run-emulator.sh workers/worker1/android-runtime/app/build/outputs/apk/debug/app-debug.apk "$PWD/att25-evidence"
```
