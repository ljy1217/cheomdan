# 첨단2-6 Android runtime reliability harness

The 2-7 experiment app separates UI/lifecycle (`BenchmarkActivity`), trial orchestration (`BenchmarkSuite`), digest operations and correctness guards (`BenchmarkOperations`), statistics (`BenchmarkStatistics`), device telemetry (`DeviceTelemetry`), and private-file output (`BenchmarkResultStore`). It remains a measurement harness, not a production mobile app.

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


## 첨단2-7 안전성 및 재현 시험

- 앱 Activity는 `Att27Bench` tag로 suite 완료를 기록하고 emulator 수집기는 같은 tag를 확인한다. 컴파일 성공이나 ABI 확인만으로 실행 성공을 선언하지 않는다.
- OpenSSL archive/버전, Android API, NDK, CMake ELF 확인은 `scripts/android-build-common.sh`에서 공유한다. baseline JNI와 후보 JNI, 두 ABI의 소스·target·산출 경로는 분리한다.

- `worker1/android-runtime-safety-2-7` 전용 branch에서만 실행합니다. JNI batch 입력은 최대 16 MiB이며 곱셈 overflow와 최대 입력 초과가 digest 전에 거부됩니다. 결과 길이도 JNI signed-size 한계를 검사합니다. 정확히 16 MiB 입력은 baseline 단건 JNI와 묶음 JNI의 SHA-256 출력이 같은지 확인합니다.
- 같은 32/80/256 byte 레코드와 1/8/64 count 입력으로 단건 JNI, direct-buffer 묶음 JNI, 포장 비용 포함 묶음 JNI를 비교합니다. 원시 CSV에는 wall time, thread CPU, 출력 일치와 측정 구간의 시작/최대 PSS 및 PSS 증가량이 있습니다. PSS는 timed section 밖의 2ms 샘플링으로 구한 process-level sampled peak이며 allocation count를 뜻하지 않습니다.
- Maven Central 429 회피를 위해 Google Cloud 문서가 Gradle 예시로 제시한 hosted mirror를 Maven Central보다 먼저 조회합니다: https://cloud.google.com/docs/buildpacks/java#configure_maven. URL은 `https://maven-central.storage-download.googleapis.com/maven2/`이며, 고정한 AGP/Gradle 좌표와 동일한 Maven Central artifact를 읽고 원래 Central을 fallback으로 둡니다. Mirror의 fresh/successful resolution은 Actions build가 통과하기 전까지 입증된 것으로 기록하지 않습니다.
- APK는 빌드 직후 APK와 `SHA256SUMS` 파일을 담은 `att27-android-debug-apk` artifact로 업로드합니다. Emulator 단계가 시작되기 전 artifact가 생성되어야 하며, 완료 후 artifact ID와 APK SHA-256을 보고합니다.
