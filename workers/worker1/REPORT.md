# worker1: fixed-stride SHA-256 batch 재평가

## 목적과 변경 범위

첨단2-2의 승인 전 기준은 SHA-256 결과 동등성은 통과했지만 x86 시간 측정이 입력 크기별로 일정한 우위를 보이지 않아 ARM64 승인 후보가 아니었다. 기존 소스를 수정하지 않고 새 구현을 별도 디렉터리에 만들었다.

이번 후보는 가변 record 배열과 offset/length 배열을 전달하는 API 대신 `input + record_count + record_bytes`를 받는 고정 폭 연속 메모리 API다. 각 record마다 독립 SHA-256 결과를 같은 순서로 출력한다. 후보는 batch당 `EVP_MD_CTX` 하나를 할당하고 record별로 EVP digest 상태를 재초기화한다. 작업량이나 digest 알고리즘을 바꾸지 않는다.

비교는 1-record 기준 호출(매 record EVP context 생성)과 fixed-stride batch 호출(매 batch context 생성)이다. 배치 수는 1, 4, 16, 64, 256이며 record 길이는 32, 80, 256바이트다. 각 시험은 20,480개 record를 처리하고 9회 반복한다. Baseline과 후보 실행 순서는 각 배치 trial마다 교대로 바꾼다. 입력은 반복마다 동일하게 생성해 둘 방식에서 같은 바이트를 읽는다. 기대 출력은 baseline에서 미리 계산하며 각 timed run 결과를 바이트 단위로 전부 비교한다.

## 실행 및 환경

요청된 입력 `/workspace/scratch/642e796acf8a/첨단2-2.zip`의 SHA-256은 `5ed7b5f5c4de5a59cd298efd5c081d4caa456527c27e4ca9fb4102b27db85f0e`이며 worktree의 기록과 일치했다. 기준 파일은 읽기만 했다. 기존 source hash: `batch_core.c`=`24f654d665f5f3081f40764f568b531447b3c45dfd4d16958be4a784a0606028`, `host_bench.c`=`e38df1ab4a319a2f21ffe5d110196c92835f65938ad02455bb8e489fbe358179`.

호스트: x86_64 Linux, GCC 14.2.0, OpenSSL 3.5.10. Android NDK, Android SDK/adb, CMake, Clang, QEMU ARM64 및 ARM64 GCC가 PATH에서 발견되지 않았다.

```sh
cd workers/worker1
sh -x ./run.sh
sh -x ./run_sanitizers.sh
```

`run.sh` 성공(exit 0): 컴파일 경고/오류 없음(`-Wall -Wextra -Werror`), self-test 통과, 270개 raw timing 행 생성. `results/build_and_run.log`에 컴파일 및 실행 trace, `results/raw_trials.csv`에 원시 샘플이 있다.

ASan+UBSan self-test 성공(exit 0): `results/sanitizers.log`. LeakSanitizer를 켠 첫 시도는 실행기에서 `LeakSanitizer has encountered a fatal error ... does not work under ptrace`로 종료 코드 1을 반환했다. 코드 누수 실패로 판정하지 않았고 LSan만 비활성화하여 ASan/UBSan를 재실행했다. 이는 메모리 누수 검증을 완료하지 못했다는 뜻이다. 최초 실패 출력은 `results/lsan-initialization-attempt.log`에 보존했다.

## 호스트 측정

아래 값은 batch 64, 20,480개 record, 9회 median이다. 시간은 nanoseconds를 밀리초로 변환했다. baseline과 후보는 같은 입력 및 결과 비교를 사용한다.

| Record bytes | Baseline wall / CPU (ms) | Fixed batch wall / CPU (ms) | C API calls (base → candidate) | EVP context allocations (base → candidate) | Copy bytes |
|---:|---:|---:|---:|---:|---:|
| 32 | 6.086 / 6.087 | 5.242 / 5.243 | 20,480 → 320 | 20,480 → 320 | 0 |
| 80 | 6.607 / 6.609 | 5.860 / 5.861 | 20,480 → 320 | 20,480 → 320 | 0 |
| 256 | 9.095 / 9.088 | 8.082 / 8.084 | 20,480 → 320 | 20,480 → 320 | 0 |

배치 1에서는 호출 수와 context 수가 동일하다. 측정 표의 입력 복사량은 0인데, 두 경로가 benchmark에서 한 번 생성해 둔 같은 연속 입력 fixture를 직접 읽기 때문이다. 실제 애플리케이션의 비연속 데이터를 연속 버퍼로 모으는 비용은 측정하지 않았다. context allocation 수는 코드에서 직접 센 `EVP_MD_CTX_new` 횟수이며 OpenSSL 내부 malloc 횟수 또는 peak RSS가 아니다.

이번 호스트 표본에서는 batch 64 후보 시간이 세 입력 크기 모두 baseline보다 낮았다. 단 batch 1에서는 후보가 baseline보다 빨라지지 않았고, 원시 trial에는 큰 시간 편차도 나타났다(예: 32-byte/batch-16 wall 표본 범위 5.44–21.86 ms). 이는 CPU co-tenancy/scheduling 등 호스트 변동과 소표본의 한계가 있으므로 수치를 ARM64 개선이나 운영 채택 근거로 쓰지 않는다. 더 큰 배치의 원시값도 CSV에 보존했으며, 이 결과는 후보의 재현 가능한 모바일 우위를 증명하지 않는다.

## 정확성, 오류 및 실패 원인

Self-test는 SHA-256 빈 입력의 고정 결과, zero-record batch, 두 record의 baseline과 batch 출력 동등성, null input, zero stride, 곱셈 overflow, null output 거부를 확인한다. 실행 결과:

```text
SELFTEST PASS empty vector, zero batch, equality, null/stride/overflow/output rejection
```

벤치마크는 3개 길이 × 5개 batch 크기 × 2개 경로 × 9회 = 270개 timing 행 모두 `outputs_equal=true`로 종료했다. 측정 중 digest 오류/결과 불일치는 없었다. 성능 실패는 아직 ARM64에서 재현·판정하지 못했다. LeakSanitizer는 실행 환경이 ptrace로 제한되어 초기화 실패했으며 누수 검증은 미완료다.

## JNI output buffer review and host staging control

Source review found the first digestFixedBatch version allocated a native count * 32 buffer, wrote digests there, called SetByteArrayRegion to copy into the already allocated Java result array, then freed the native buffer. For each call that explicitly added one native output allocation of count * 32 bytes and one output copy of count * 32 bytes. It temporarily held the Java result plus that native output buffer.

The JNI wrapper now instead obtains the newly allocated result array with GetByteArrayElements and writes digests directly through that JNI view. On success it calls ReleaseByteArrayElements(..., 0) to commit writes and release any VM copy. If digesting fails, it calls ReleaseByteArrayElements(..., JNI_ABORT) and returns no result; the array is newly created and not exposed elsewhere. It preserves a pending JNI exception from element acquisition/release and reports digest failure only when no exception is pending.

This removes the wrapper's explicit malloc and SetByteArrayRegion. JNI permits GetByteArrayElements either to return array storage or a temporary copy, so the VM may still allocate/copy count * 32 bytes and mode 0 may copy those bytes back. Therefore reduced total peak memory or copy count is **not guaranteed** without measuring on the target VM. Correct output and exception handling still require an Android runtime test.

Because JNI headers/runtime are unavailable locally, I separately measured only the native output staging mechanism in src/output_staging_bench.c: 50,000 repetitions comparing a preallocated destination written once with a stand-in for the native malloc + digest-output write + SetByteArrayRegion copy + free path. This excludes hashing, JNI calls, Java allocation, GC, and any VM-internal GetByteArrayElements behavior. It is a C mechanism control, not a JNI benchmark. Raw data: results/output_staging_host.csv; build trace: results/output_staging_build.log.

| Batch records | Output bytes | Direct-destination control (wall ms) | Native malloc + extra region copy control (wall ms) | Staging allocations / 50k calls |
|---:|---:|---:|---:|---:|
| 1 | 32 | 0.341 | 0.629 | 50,000 |
| 4 | 128 | 0.359 | 0.655 | 50,000 |
| 16 | 512 | 0.596 | 1.309 | 50,000 |
| 64 | 2,048 | 1.342 | 3.313 | 50,000 |
| 256 | 8,192 | 4.016 | 9.343 | 50,000 |

Each row is a single host run, not a statistical performance result. Both controls produced byte-equal output. These observations quantify the explicit C staging operations on this host only; they cannot predict whether ART's GetByteArrayElements returns direct storage or a copy.

## Android JNI/NDK scaffold

`android/NativeBatch.java`, `android/native_stride_jni.c`, `android/CMakeLists.txt`, `android/build-android-arm64.sh`를 추가했다. JNI baseline은 heap `byte[]` 한 개당 native call 하나, 후보는 direct `ByteBuffer`의 고정 폭 records를 한 call로 넘긴다. JNI 함수는 새 fixed-stride API를 호출한다. 기존 EVP SHA-256 알고리즘과 결과 계약은 그대로다. JNI batch는 결과를 순서대로 연결한 `byte[]`로 반환한다.

NDK build script는 기준 worker script와 같은 Android NDK 27.3.13750724 convention, API 26, OpenSSL 3.5.10 archive hash pin을 사용하며 `arm64-v8a` shared object를 빌드한 뒤 ELF AArch64 machine type를 확인한다. 스크립트와 실제 CI 실행 command는 `android/README.md`에 기록했다.

이 wrapper와 CMake target은 현재 환경에 Android NDK/SDK, CMake, `adb`가 없어 **아직 빌드하지 않았다**. 따라서 Android ABI build 성공은 미확인이다. 향후 NDK cross-build 성공 시에도 그것은 컴파일/링크/ELF 검사만 증명한다. Java class가 Android app에서 컴파일/패키징되는지, JNI가 기기에서 로드·실행되는지, 결과 정확성·속도는 별도 Android runtime 시험이 필요하다. 휴대폰 실행, 배터리/열 결과가 없다.

## 미실시와 다음 검증

- 신규 fixed-stride 후보의 ARM64 Linux 실행과 Android NDK ABI 교차 빌드는 GitHub Actions에서 완료했다. 실제 Android 휴대폰 실행은 미실시.
- JNI 경계 비용, Java heap/direct buffer의 준비·복사 비용은 미측정. C API calls는 JNI 호출 횟수가 아니다.
- peak memory/RSS, OpenSSL 내부 할당 수, 배터리, 전력, 열, 장기 반복 안정성은 미측정.
- 다음 단계는 실제 Android 앱에 JNI 라이브러리를 패키징하고, 연결된 휴대폰에서 같은 해시 결과·시간·메모리·전력·온도를 측정하는 것이다. Linux ARM64 및 Android ABI 교차 빌드 수치를 휴대폰 배터리 절감률로 바꾸지 않는다.

## 의존성 및 라이선스

OpenSSL EVP SHA-256 시스템 라이브러리를 사용하며 개발 환경은 OpenSSL 3.5.10이다. OpenSSL 3.x 자체는 Apache-2.0 계열 라이선스를 따른다. 이 deliverable의 신규 C 코드에는 별도 LICENSE 파일을 추가하지 않았다. 재사용 전 프로젝트 소유자에게 코드 재배포/사용 권한을 확인한다. 외부 OpenSSL 코드를 복사하거나 수정하지 않았다.

## 감독관 독립 재시험 및 GitHub Actions

감독관이 별도 사본에서 `sh ./run.sh`, `sh ./run_sanitizers.sh`를 다시 실행했다. 270개 결과가 모두 일치했고 ASan/UBSan 자가시험도 통과했다. CI는 OpenSSL 3.0.13을 사용했으며 호스트 측 agent 실행은 OpenSSL 3.5.10을 사용했다. 비교 작업 안에서는 두 경로가 같은 runner·동일 입력·동일 SHA-256 구현/정확성 확인을 사용했다.

Worker1 브랜치 `worker1/arm64-batch-retest`, 시험 대상 커밋 `3d4cfe3c2e83e0e5c9cfe0dd41e9afaea1214904`, [GitHub Actions 실행](https://github.com/ljy1217/cheomdan/actions/runs/48468533154)은 전체 성공했다. 실제 x86_64 및 `aarch64` Linux runner에서 각각 270개 timing 표본 행이 모두 `outputs_equal=true`였다. 두 runner의 output-staging control도 10/10 행에서 일치했다. x86_64 ASan/UBSan 시험은 통과했다.

ARM64 Linux 후보 실행에서 20,480개 record를 9회씩 재고 batch 64의 중앙 wall time은 다음과 같았다.

| 입력 길이 | record별 baseline | fixed-stride 후보 | 관측 차이 | context 할당 수 (20,480 records) |
|---:|---:|---:|---:|---:|
| 32 B | 8.568 ms | 7.810 ms | -8.8% | 20,480 → 320 |
| 80 B | 9.110 ms | 8.327 ms | -8.6% | 20,480 → 320 |
| 256 B | 10.890 ms | 10.112 ms | -7.1% | 20,480 → 320 |

같은 `aarch64` runner에서 batch 1은 각각 +0.7%, +0.6%, +0.3% 느렸다. 따라서 batch API 자체가 항상 이득이라고 판정하지 않는다. batch 4·16·64·256은 이 한 번의 hosted ARM64 실행과 9회 반복에서 관측상 더 빨랐지만, 실기기/JNI end-to-end 결과는 아니다. 시간값은 runner 내 비교 실험의 중앙값이며 휴대폰이나 배터리·발열 값이 아니다. 모든 크기·batch별 원시 측정행은 `results/github-ci-arm64.csv`에 보존했다.

Android NDK job은 기준 JNI 코드와 이 후보의 JNI wrapper를 각각 NDK 27.3.13750724, API 26, `arm64-v8a`로 빌드·링크하고 AArch64 ELF 형식을 확인했다. 이건 Android ABI 교차 빌드 성공이다. Android 앱의 Java 컴파일·APK 패키징, 기기의 JNI 호출/출력 검증은 아직 아니다. `GetByteArrayElements`가 VM 복사본을 반환하는지는 기기에서만 확인할 수 있다.

운영 판정은 **조건부 기술 후보**다. ARM64 Linux에서 일관된 이 배치 시험 우위는 재현됐으나 아직 실제 휴대폰 측정이 없고, 배치 1은 이득이 없다. 모바일1 적용 또는 운영 채택을 승인하지 않는다.


## 첨단2-10 bounded memory update

The fixed-stride JNI method now accepts a reusable direct output `ByteBuffer`. Java checks type, writability, count/stride multiplication, existing 16 MiB input/output caps, and both capacities before entering native code. JNI repeats the cap/capacity checks and rejects overlapping input/output address ranges before hashing. The native hot path writes each digest directly into caller-owned direct memory; it allocates no output staging buffer and requests no Java-array result copy. The baseline one-array `digestOne` path remains unchanged because pinning a large heap array across hashing would trade copies for a potentially long critical-array hold. Device-side performance and ART behavior are unmeasured until an Android runtime is available.
