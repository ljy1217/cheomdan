# 첨단2-11 · 첨단2-10 원본 전수 분석 및 구조 정리 기록

## 기준 원본과 GitHub 상태

- 대상 저장소만 확인: `ljy1217/cheomdan` (repository ID `1490726044`).
- 입력 ZIP SHA-256: `d6971cddacb4155b6a4a22b03093b926dbd02751e4d364c012571f7c5612d2cc` — 지시서 값과 일치.
- 입력 APK: 12,660,500 bytes, SHA-256 `108a1e05b439690bdb9dca709bc48a90c2b0756b1cddb6790bbae3d7630d6dcc` — ZIP의 APK 기록과 일치.
- GitHub `worker1/att2-10-memory-bounded-jni-merkle` HEAD는 `91e36a3bf7522d6ef8fe7e76e7f752614aa8024c`; ZIP에 적힌 source commit과 일치. 해당 브랜치에는 그보다 새로운 commit이 없었다.
- `main` HEAD는 `96f9c1cd90e5f709ca55720d7275666e42a28844`이며 첨단2-10 branch의 조상이다. 첨단2-10 후보는 그 뒤 `ec442d6 → 0a7fa45 → 91e36a3` 순으로 진행되었다. 2-11 작업은 `91e36a3`에서 `cleanup/att2-11-code-organization`으로 분기했고 main/worker branch를 변경하지 않는다.
- 첨단2-10 ZIP에는 146 files, 그중 SHA manifest 자체를 제외한 145개 manifest row가 있다. ZIP CRC, manifest, APK hash 확인을 통과했다.
- ZIP은 Git commit의 120 tracked file을 전부 포함하고, 26 package-only items (APK 1, `ci/emulator-evidence/` 24, `제출기록.md` 1)를 추가 포함한다. ZIP package metadata/measurement 중 commit 내용과 달랐던 tracked file은 `APK-SHA256.txt`, `SHA256SUMS.txt`, `docs/att2-10-development.md`, `workers/worker2/results-2-9.csv` 4개다. 그 CSV는 120행 전부 `wall_ns`와 `cpu_ns` 값이 다른 별도 실행 측정치라 보존한다.

## 실제 실행 경로와 기준 구분

### JNI / Android benchmark

`BenchmarkActivity.onCreate`의 시작 버튼 또는 `autorun` → 단일 `ExecutorService` → `BenchmarkSuite.run` → `BenchmarkOperations` → `NativeBatch` Java API → `native_stride_jni.c` JNI entry → `stride_batch.c` fixed-stride digest → baseline `batch_core.c`/OpenSSL SHA-256. Suite는 같은 입력으로 단건 baseline과 direct-buffer batch를 비교하고, output equality를 검사한 뒤 wall/thread CPU/PSS/thermal/battery 자료를 저장한다. `BenchmarkResultStore`는 app-private report와 CSV를 기록한다.

Java/JNI 입력·출력 크기와 곱셈, direct buffer, output writability, capacity, overlap, 기존 16 MiB caps는 해시 전에 검사된다. `runGuardTests`는 APK 실행 시 시험되며, source/NDK compile 또는 APK 조립만으로 통과 처리하지 않는다. 2-10의 APK는 debug research harness다.

`android-runtime/scripts/build-runtime-libs.sh`는 root `scripts/android-build-common.sh`의 pinned toolchain/OpenSSL helper로 arm64-v8a와 x86_64 후보 JNI `.so`를 만든다. Gradle sourceSet이 이를 app APK에 넣는다. `scripts/build-android-arm64.sh`는 별도 baseline JNI cross-build라 후보 `.so`와 섞지 않는다. `native-ci.yml`은 baseline·host C·sanitizer·Android ARM64 NDK를 담당하고, `worker1-android-runtime.yml`은 APK 조립·보존 및 조건부 emulator runner를 담당한다.

### Merkle proof

호출자들은 `merkle_frontier.py` public compatibility façade를 import한다. Object API는 `merkle_individual.py`, `merkle_shared_paths.py`, `merkle_frontier_verify.py`의 dictionary/compact verifier로 간다. Wire API는 `parse_frontier_proof` → A2MF framing·cap checks → `FrontierProof`의 immutable read-only leaf memoryviews → compact verifier → exact leaf index set, duplicate/missing/superfluous frontier, hash/root equality checks 순서다. 이 코드는 연구·벤치마크이며 app-facing verifier caller는 확인되지 않았다.

기존 cap source는 `merkle_common.py`의 tree≤65,536, batch≤4,096, leaf≤1 MiB, total leaf≤16 MiB, frontier≤65,536, hash calls≤69,632다. 19,300,372-byte serialized cap은 이 제한에서 framing overhead를 계산한 값이다. Wire parser를 `merkle_common.py`에서 분리했고, wire API가 검증자 입력의 cheap type/size 오류를 먼저 거절하도록 해 parsed containers 생성을 피한다.

### Archive, rejected experiment, benchmarks

`archive/첨단2-2/worker2/` old adaptive cache는 현재 import/CI caller가 없다. 지우거나 current algorithm에 복사하지 않고 보존한다. `experiments/rejected_hash_streaming.py`는 production verifier에서는 사용되지 않았지만 첨단2-10 당시 `test_merkle_frontier.py`가 import했고 worker2 CI가 그 test module을 실행해 CI test path에 들어가 있었다. 첨단2-11에서는 해당 import/assertions를 분리하고, `experiments/check_rejected_hash_streaming.py`로 수동 확인만 남겼다. 현재 CI는 이 실험을 실행하지 않는다; 과거 `benchmark-2-6.py`, reports, raw results는 보존한다.

첨단2-10 wire benchmark의 copy reference는 compact verifier를, wire API는 dictionary verifier를 호출했다. 입력과 hash call은 같았으나 검증 알고리즘이 달라 parser-only timing 비교로 볼 수 없었다. 2-11 byte API는 compact verifier를 사용하고, copy/view method 둘 다 같은 verifier를 거치도록 했다. 새 raw 결과는 `workers/worker2/results-2-11/`에 저장하며 2-10 CSV를 덮지 않는다.

## 변경 설계와 실제 변경

| Owner | Files | Change | Reason / safety |
|---|---|---|---|
| Worker 1 | `workers/worker1/android/README.md` | API signature and return type corrected to void with caller-owned output direct buffer. | Documentation now matches Java/JNI implementation and caps. |
| Worker 1 | Android Activity/Suite/Operations/Telemetry/ResultStore, manifest, Gradle settings | ATT211 tags, app title, Android version code 11/version name 2.11.0, versioned output names; boundary guards remain after timed/PSS samples. | The harness no longer labels unknown/emulator execution as physical-phone testing; guard allocations cannot contaminate performance samples; prior output files remain separate. |
| Root | Android build/emulator scripts and workflows | New cleanup branch runs native/NDK/Android APK build, verifies APK signature, and skips emulator packages/run. | Avoid repeats of known KVM failure; retain tests that can run. |
| Worker 2 | `merkle_wire.py`, `merkle_common.py`, `merkle_frontier.py`, `merkle_frontier_verify.py` | Moved A2MF wire format into its own module; preserved public façade; cheap invalid arguments fail before parse; parsed bytes use existing compact verifier. | Keeps all proof limits and exact proof checks; aligns benchmark verification path. |
| Worker 2 | `test_merkle_frontier.py`, `experiments/check_rejected_hash_streaming.py` | Removed rejected candidate from current CI suite; retained a standalone manual check. | Historical implementation, reports, and old results remain in place, but current algorithm and CI do not execute the candidate. |
| Root / Worker 2 | `benchmark-2-10.py`, `worker2-ci.yml`, docs and versioned results | Added output path option defaulting to 2-11 results and identical verifier comparison. | New measurements do not overwrite 2-10 logs or CSV. |

## Local results on the 2-11 working tree

- Merkle: 14/14 unit tests passed, including normal roots, malformed proofs, caps, zero-copy views, and cheap-invalid-argument prechecks. Separate manual rejected-experiment check passed and was not invoked by the CI command.
- `benchmark.py`: 240 rows, four verifier methods, five repetitions per case; its own correctness and memory replay checks passed. Raw data and console output are in `workers/worker2/results-2-11/`.
- Worker1 C fixed-stride host self-test passed; x86 ASan/UBSan self-test passed. These are host checks, not Android runtime.
- Wire benchmark: five repetitions per case, same compact verifier and same hash count/input bytes for bounded copy and zero-copy paths. Latest recorded local medians:

| Leaves × bytes | Copy parser + compact verifier (time / peak) | Zero-copy parser + same verifier (time / peak) | Hash calls / bytes |
|---|---:|---:|---:|
| 64 × 64 | 0.19 ms / 15,458 B | 0.22 ms / 21,114 B | 127 / 8,255 B |
| 1,024 × 256 | 2.86 ms / 552,886 B | 3.08 ms / 445,494 B | 2,047 / 329,663 B |
| 4,096 × 4,096 | 26.32 ms / 18,317,766 B | 22.47 ms / 2,159,094 B | 8,191 / 17,047,487 B |

Small input is slower and uses more traced peak with wire views; medium input saves memory but is slower; the 4,096 × 4 KiB case saves about 88% of traced peak and was faster in this local run. This is a Python/Linux host result, not Android or phone evidence. No battery/power or thermal benefit is asserted.

## 146-file inventory from 첨단2-10-원본.zip

Every input archive member is listed below. The role column records its observed caller/build/test relationship or evidentiary purpose. “Preserve” means retain until a reference/reproduction review justifies change; it does not imply the file is current executable code.

| Relative path | Role / observed reference | Class | Decision |
|---|---|---|---|
| `.github/workflows/native-ci.yml` | 실행: baseline C, worker1 fixed-stride matrix, sanitizer, Android ARM64 NDK 교차 빌드. | workflow | 유지; 새 cleanup 브랜치도 후보 검증에 연결. |
| `.github/workflows/worker1-android-runtime.yml` | 실행: arm64-v8a/x86_64 JNI, debug APK 조립·artifact 보존, 조건부 emulator. | workflow | 유지; 2-11 branch에서 APK는 만들고 KVM emulator는 건너뜀. |
| `.github/workflows/worker2-ci.yml` | 실행: worker2 단위시험, 240행 algorithm benchmark, wire-parser benchmark; x86_64/Linux ARM64. | workflow | 유지; rejected streaming은 호출하지 않도록 분리. |
| `APK-SHA256.txt` | 첨단2-10 debug APK 커밋·크기·SHA-256·ABI·실행 한계 기록. | 제출/무결성 | 기준 기록 보존; 2-11에는 새 기록으로 교체가 아닌 새 산출물. |
| `README.md` | 저장소 범위, 기준·재현 방법, 실험실 상태. | 공통 문서 | 현재 branch/제품 범위 설명을 2-11 상태와 맞춤. |
| `SHA256SUMS.txt` | 현재 ZIP 내부 파일 145개의 SHA-256 인덱스. | 제출/무결성 | ZIP 조립 후 재생성; 기존 매니페스트는 기준 자료로 보존. |
| `archive/첨단2-2/BASELINE-README.md` | purpose checked by path, file type, package manifest and caller references. | 기타 자료 | preserve pending further reference evidence. |
| `archive/첨단2-2/CHANGELOG.md` | purpose checked by path, file type, package manifest and caller references. | 기타 자료 | preserve pending further reference evidence. |
| `archive/첨단2-2/worker2/README.md` | 2-2 cache 연구의 당시 보고서·입력·결과·의존성·체크섬 기록. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/SHA256SUMS` | 2-2 cache 연구의 당시 보고서·입력·결과·의존성·체크섬 기록. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/WORKER2-REPORT.md` | 2-2 cache 연구의 당시 보고서·입력·결과·의존성·체크섬 기록. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/adaptive_memo.py` | 종료한 adaptive cache 구현. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/benchmark.py` | cache 후보 비교기. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/cost-breakdown.csv` | 2-2 cache 연구의 당시 보고서·입력·결과·의존성·체크섬 기록. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/cost_breakdown.py` | 비용 산출 연구 코드. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/raw-summary.csv` | 2-2 cache 연구의 당시 보고서·입력·결과·의존성·체크섬 기록. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/requirements.txt` | 2-2 cache 연구의 당시 보고서·입력·결과·의존성·체크섬 기록. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/results.csv` | 2-2 cache 연구의 당시 보고서·입력·결과·의존성·체크섬 기록. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `archive/첨단2-2/worker2/test_adaptive_memo.py` | cache 후보 시험. 현재 importer/CI 참조 없음. | 과거 연구 보존 | 보존; 신규 실행 경로로 복사하지 않음. |
| `artifacts/app-debug.apk` | 첨단2-10 APK binary; its size/hash are recorded in APK-SHA256.txt. | APK artifact | 2-10 history; next package includes a new commit-matched APK once. |
| `baseline/첨단2-2/worker1/README.md` | 2-2 baseline build environment·raw measurements·run log; comparison/replay evidence. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/android/CMakeLists.txt` | 2-2 baseline build environment·raw measurements·run log; comparison/replay evidence. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/android/NativeBatch.java` | 2-2 baseline build environment·raw measurements·run log; comparison/replay evidence. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/android/native_batch_jni.c` | 2-2 baseline build environment·raw measurements·run log; comparison/replay evidence. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/results/build_environment.txt` | 2-2 baseline build environment·raw measurements·run log; comparison/replay evidence. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/results/raw_trials.csv` | 2-2 baseline build environment·raw measurements·run log; comparison/replay evidence. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/results/run.log` | 2-2 baseline build environment·raw measurements·run log; comparison/replay evidence. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/run_host.sh` | baseline C build·test·CSV runner; CI native workflow가 실행. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/src/batch_core.c` | baseline SHA-256 core; candidate 및 native CI가 include/link. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/src/batch_core.h` | baseline C API; host/CMake callers가 include. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `baseline/첨단2-2/worker1/src/host_bench.c` | baseline host timing/self-test entrypoint. | 기준/호환 코드 또는 증거 | 보존; candidate로 덮지 않음. |
| `ci/emulator-evidence/adb-devices.exit` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-devices.stderr.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-devices.stdout.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-logcat.exit` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-logcat.stderr.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-logcat.stdout.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-wait-for-device.exit` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-wait-for-device.stderr.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/adb-wait-for-device.stdout.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/avd-create.exit` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/avd-create.stderr.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/avd-create.stdout.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/avd-paths.txt` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/emulator-kill.exit` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/emulator-kill.stderr.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/emulator-wait.exit` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/emulator-wait.stderr.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/emulator.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/emulator.pid` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/exit-status.txt` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/maven-resolution-SHA256SUMS.txt` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/maven-resolution.txt` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/runner.log` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `ci/emulator-evidence/script-exit-status.txt` | 첨단2-10 Android emulator/ADB command evidence and KVM failure/status; evidence, not a current successful app runtime. | CI/실행 증거 | 보존; do not repeat the known failed emulator attempt. |
| `docs/att2-10-development.md` | 2-10 implementation, benchmark and runtime limits. | 기준·기술 문서 | 보존; 2-11에서 현재 사실과 다른 주장만 바로잡음. |
| `docs/att2-2-7-cleanup.md` | 2-7 structure consolidation completion/evidence. | 기준·기술 문서 | 보존; 2-11에서 현재 사실과 다른 주장만 바로잡음. |
| `docs/att2-2-baseline.md` | 2-2 baseline provenance and test record. | 기준·기술 문서 | 보존; 2-11에서 현재 사실과 다른 주장만 바로잡음. |
| `docs/att2-2-source-hashes.txt` | 2-2 source hashes. | 기준·기술 문서 | 보존; 2-11에서 현재 사실과 다른 주장만 바로잡음. |
| `docs/att2-9-implementation-notes.md` | 2-9 implementation/resource-cap basis. | 기준·기술 문서 | 보존; 2-11에서 현재 사실과 다른 주장만 바로잡음. |
| `scripts/android-build-common.sh` | worker1 baseline/candidate Android build scripts가 pinned OpenSSL·NDK/CMake·ELF 검증 helper를 공유. | 공통 빌드 | root owner 유지; 새 ABI/procedure 중복 금지. |
| `scripts/build-android-arm64.sh` | 첨단2-2 baseline JNI ARM64 cross-build; common helper 호출. | baseline 빌드 | baseline 비교용 유지. |
| `workers/worker1/ATT26-CI-RESULTS.md` | worker1 historical CI outcome/report/hash list. | 워커1 보고/manifest | 보존; only refresh candidate manifest after code update. |
| `workers/worker1/ATT27-CI-RESULTS.md` | worker1 historical CI outcome/report/hash list. | 워커1 보고/manifest | 보존; only refresh candidate manifest after code update. |
| `workers/worker1/REPORT.md` | worker1 historical CI outcome/report/hash list. | 워커1 보고/manifest | 보존; only refresh candidate manifest after code update. |
| `workers/worker1/SHA256SUMS` | worker1 historical CI outcome/report/hash list. | 워커1 보고/manifest | 보존; only refresh candidate manifest after code update. |
| `workers/worker1/android-runtime/.gitignore` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android-runtime/ATT25-RELIABILITY.md` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android-runtime/BASELINE-INTEGRITY.md` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android-runtime/LICENSES.md` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android-runtime/README.md` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android-runtime/app/build.gradle` | Manifest, Gradle/sourceSets, jniLibs and activity packaging for debug harness. | Android build config | 유지; two ABIs linked to candidate JNI. |
| `workers/worker1/android-runtime/app/src/main/AndroidManifest.xml` | Manifest, Gradle/sourceSets, jniLibs and activity packaging for debug harness. | Android build config | 유지; two ABIs linked to candidate JNI. |
| `workers/worker1/android-runtime/app/src/main/java/org/att23/worker1/runtime/BenchmarkActivity.java` | app entry/UI/lifecycle → suite 실행, PASS/FAIL marker. | 현재 Android 시험 코드 | 유지; tags/output labels aligned to ATT211, no product claim. |
| `workers/worker1/android-runtime/app/src/main/java/org/att23/worker1/runtime/BenchmarkOperations.java` | baseline/direct batch dispatch, packing, boundary guards. | 현재 Android 시험 코드 | 유지; tags/output labels aligned to ATT211, no product claim. |
| `workers/worker1/android-runtime/app/src/main/java/org/att23/worker1/runtime/BenchmarkResultStore.java` | app-private report/CSV output. | 현재 Android 시험 코드 | 유지; tags/output labels aligned to ATT211, no product claim. |
| `workers/worker1/android-runtime/app/src/main/java/org/att23/worker1/runtime/BenchmarkStatistics.java` | trial summary statistics. | 현재 Android 시험 코드 | 유지; tags/output labels aligned to ATT211, no product claim. |
| `workers/worker1/android-runtime/app/src/main/java/org/att23/worker1/runtime/BenchmarkSuite.java` | warmup/trials/modes, byte comparison, timing/PSS summaries. | 현재 Android 시험 코드 | 유지; tags/output labels aligned to ATT211, no product claim. |
| `workers/worker1/android-runtime/app/src/main/java/org/att23/worker1/runtime/DeviceTelemetry.java` | device type, PSS, thermal and battery readings. | 현재 Android 시험 코드 | 유지; tags/output labels aligned to ATT211, no product claim. |
| `workers/worker1/android-runtime/build.gradle` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android-runtime/gradle.properties` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android-runtime/scripts/build-runtime-libs.sh` | calls root helper and builds/copies arm64-v8a and x86_64 JNI .so. | Android test runner | 유지; emulator result schema is aligned, KVM branch explicitly skipped. |
| `workers/worker1/android-runtime/scripts/run-emulator.sh` | installs APK, polls bounded suite, collects marker/CSV/hash when permitted. | Android test runner | 유지; emulator result schema is aligned, KVM branch explicitly skipped. |
| `workers/worker1/android-runtime/settings.gradle` | Gradle settings/config or reliability/license/build evidence for debug harness. | Android build/doc/evidence | 보존; versioned historical reliability claims remain labeled by originating run. |
| `workers/worker1/android/CMakeLists.txt` | builds JNI .so from wrapper and stride core. | 현재 JNI 코드/빌드 증거 | API and description remain synchronized; no deleting baseline. |
| `workers/worker1/android/NativeBatch.java` | Java API; called from BenchmarkOperations, loads JNI and validates direct-buffer args. | 현재 JNI 코드/빌드 증거 | API and description remain synchronized; no deleting baseline. |
| `workers/worker1/android/README.md` | JNI contract, caps, ABI build and runtime limits. | 현재 JNI 코드/빌드 증거 | API and description remain synchronized; no deleting baseline. |
| `workers/worker1/android/build-android-arm64.sh` | candidate ARM64 NDK build; shares root build helper. | 현재 JNI 코드/빌드 증거 | API and description remain synchronized; no deleting baseline. |
| `workers/worker1/android/native_stride_jni.c` | JNI entry called from NativeBatch; checks buffers and bridges to C batch API. | 현재 JNI 코드/빌드 증거 | API and description remain synchronized; no deleting baseline. |
| `workers/worker1/results-2-10/native-sanitizers.log` | 2-10 native self-test and sanitizer raw logs. | 시험 증거 | 보존; not overwritten. |
| `workers/worker1/results-2-10/native-selftest.log` | 2-10 native self-test and sanitizer raw logs. | 시험 증거 | 보존; not overwritten. |
| `workers/worker1/results/build_and_run.log` | prior native build/sanitizer/output-staging log; replay evidence. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/environment.txt` | host build/compiler environment record. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/github-ci-arm64.csv` | host or GitHub x86_64/ARM64 timing/output-staging raw measurements; evidence, not phone metrics. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/github-ci-staging-arm64.csv` | host or GitHub x86_64/ARM64 timing/output-staging raw measurements; evidence, not phone metrics. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/github-ci-staging-x86.csv` | host or GitHub x86_64/ARM64 timing/output-staging raw measurements; evidence, not phone metrics. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/github-ci-x86.csv` | host or GitHub x86_64/ARM64 timing/output-staging raw measurements; evidence, not phone metrics. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/lsan-initialization-attempt.log` | prior native build/sanitizer/output-staging log; replay evidence. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/output_staging_build.log` | prior native build/sanitizer/output-staging log; replay evidence. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/output_staging_host.csv` | host or GitHub x86_64/ARM64 timing/output-staging raw measurements; evidence, not phone metrics. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/raw_trials.csv` | host or GitHub x86_64/ARM64 timing/output-staging raw measurements; evidence, not phone metrics. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/results/sanitizers.log` | prior native build/sanitizer/output-staging log; replay evidence. | 시험 증거 | 보존; add new versioned result path. |
| `workers/worker1/run.sh` | source runner or benchmark/helper related to C/JNI test path. | 워커1 시험/support file | call graph reviewed; preserve unless future caller scan justifies change. |
| `workers/worker1/run_output_staging_bench.sh` | source runner or benchmark/helper related to C/JNI test path. | 워커1 시험/support file | call graph reviewed; preserve unless future caller scan justifies change. |
| `workers/worker1/run_sanitizers.sh` | source runner or benchmark/helper related to C/JNI test path. | 워커1 시험/support file | call graph reviewed; preserve unless future caller scan justifies change. |
| `workers/worker1/src/bench.c` | host comparison/self-test entrypoint. | 현재 C 후보/host test | 유지; C source and run script are actual test path. |
| `workers/worker1/src/output_staging_bench.c` | isolated output-allocation control benchmark. | 현재 C 후보/host test | 유지; C source and run script are actual test path. |
| `workers/worker1/src/stride_batch.c` | fixed-stride candidate core, called by JNI and host bench. | 현재 C 후보/host test | 유지; C source and run script are actual test path. |
| `workers/worker1/src/stride_batch.h` | candidate C interface/caps. | 현재 C 후보/host test | 유지; C source and run script are actual test path. |
| `workers/worker2/README-2-6.md` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 워커2 문서/재현 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/README.md` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 워커2 문서/재현 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/REPORT-2-4.md` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/REPORT-2-6.md` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/REPORT-2-7.md` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/SHA256SUMS-2-4.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/SHA256SUMS-2-6.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/SHA256SUMS-2-7.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/benchmark-2-10.py` | bounded copy versus zero-copy wire benchmark; writes new versioned 2-11 output path. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/benchmark-2-4-local-console.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/benchmark-2-6-console.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/benchmark-2-6.py` | prior rejected-streaming comparison; retained manual/historical, not CI. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/benchmark-2-7-console.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/benchmark-2-7.py` | prior verifier comparison; historical conditions retained. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/benchmark-2-9-console.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/benchmark-2-9.py` | prior cap overhead comparison; historical data goes to 2-9 output. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/benchmark.py` | 240-row four-method algorithm comparison; current CI entrypoint. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/experiments/rejected_hash_streaming.py` | rejected streaming-hash candidate; earlier test imported it from active test_merkle_frontier.py, while workflow explicitly runs that file. | 분리된 실험 코드 | candidate remains archived under experiments; active CI imports/calls removed, manual check retained. |
| `workers/worker2/github-ci-arm64.csv` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/github-ci-x86.csv` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/merkle_common.py` | proof models, verifier caps, common validation, hashes/tree fixtures; A2MF parser was mixed in and is moved to merkle_wire.py. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/merkle_frontier.py` | public compatibility façade imported by benchmarks/tests. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/merkle_frontier_verify.py` | dictionary/compact frontier verification and bytes API; bytes API now uses compact verifier. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/merkle_individual.py` | individual-path verifier; called by façade, tests, algorithm benchmark. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/merkle_shared_paths.py` | shared proof-path verifier; called by façade, tests, algorithm benchmark. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/results-2-10/benchmark-console.txt` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/results-2-10/merkle-wire-benchmark.csv` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/results-2-4-local-x86.csv` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/results-2-6.csv` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/results-2-7.csv` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/results-2-9.csv` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/test_merkle_frontier.py` | current proof/payload/wire-limit and malformed input tests; explicit CI entrypoint. | 현재 Merkle 코드/시험 | maintain; façade/imports and CI callers verified. |
| `workers/worker2/tests-2-4-local.log` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/tests-2-6.log` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `workers/worker2/tests-2-7.log` | versioned Merkle benchmark, test, raw result, console log, report, dependency or checksum evidence. | 시험·보존 증거 | 보존; each run and hash file is tied to its original condition. |
| `제출기록.md` | ZIP-only record for source commit, CI, APK hash, and tests. | 제출 기록 | preserve, update only in the next versioned submission. |
| `첨단2-8-인수정보.md` | 첨단2-8 integration baseline provenance and handoff record; package/reference context only, not executable source. | 기준·인수 기록 | preserve; do not use as a newer code base than 2-10. |

## Remaining execution status

- At report generation, local source/analysis/tests are complete. GitHub Actions for the new commit are pending; after push, record each workflow run and verify the commit SHA before package submission.
- Emulator run is skipped on the new cleanup branch and the emulator image is not installed there. Physical Android execution, thermal, battery, and power measurements remain unperformed unless separately logged from an actual device.
- The next deliverable must include the current source plus the APK built from the final source commit, a separate APK, signature verification output, ZIP/APK SHA-256, and the workflow/test status. No old ZIP is nested in it.
