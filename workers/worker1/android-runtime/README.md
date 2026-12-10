# 첨단2-6 Android runtime reliability harness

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
bash workers/worker1/android-runtime/scripts/run-emulator.sh workers/worker1/android-runtime/app/build/outputs/apk/debug/app-debug.apk "$PWD/att26-evidence"
```


## 첨단2-6 실행판

- 전용 브랜치 `worker1/android-real-runtime-2-6`에서만 workflow가 실행됩니다. C/JNI 알고리즘과 앱 시험 코드는 기준판 그대로 둡니다.
- JNI 라이브러리 빌드와 debug APK 조립이 끝나면 `att26-android-debug-apk` artifact를 먼저 업로드합니다. APK artifact 업로드 및 ID 확인을 통과해야 에뮬레이터 단계에 진입합니다.
- 에뮬레이터 시험은 workflow에서 1회만 시작하며 재시도 설정은 없습니다. 결과 APK, emulator/adb/logcat 로그, exit status는 `if: always()` artifact로 보존합니다.
- APK artifact가 만들어졌다는 사실은 APK 빌드 성공을 뜻합니다. 에뮬레이터 성공은 앱 설치·실행 후 `ATT24_SUITE=PASS`와 exit status `0`이 확인된 경우에만 기록합니다. 물리 Android 기기 시험이나 전력 개선으로 해석하지 않습니다.
