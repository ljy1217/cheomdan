# 첨단2 독립 정리 작업 · 통합·정리 기록

## 기준과 범위

- 독립 브랜치: `cleanup/att2-2-7-structure`
- 워커1 기준: `worker1/android-runtime-safety-2-7` at `4d2ed8e6d4c9cff95538f7ce4efe68f49e2fd7a3`
- 워커2 기준: `worker2/merkle-resource-caps-2-7` at `6ddd72098e8cac12996648f3bcefe81e19a79059`
- 공통 조상 / 기준 원본: `main` at `96f9c1cd90e5f709ca55720d7275666e42a28844`

워커1과 워커2의 전체 branch diff를 main 대비로 대조했다. 양쪽 변경 파일 경로가 서로 겹치지 않아 병합 충돌은 없었다. 두 작업 커밋은 독립 정리 브랜치의 통합 이력에만 넣었고, `main`, 전달판 브랜치, 원래 워커 브랜치는 변경하지 않았다. 저장소에는 운영용 verifier나 일반 사용자용 Android 앱이 없으며, 이 브랜치도 실험 코드다.

## 실제 코드 정리

### Android 시험 앱

기존 `BenchmarkActivity.java`의 여러 책임을 다음 클래스로 옮겼다. 화면과 Activity lifecycle은 `BenchmarkActivity`, trial 조정과 CSV schema는 `BenchmarkSuite`, JNI 호출·입력 구성·정확성 guard는 `BenchmarkOperations`, 통계는 `BenchmarkStatistics`, PSS/배터리/온도/에뮬레이터 식별은 `DeviceTelemetry`, 앱 내부 파일 저장은 `BenchmarkResultStore`가 담당한다.

시험 크기, warm-up/trial/repeat 수, 비교 모드 순서, digest 호출 방식, guard 조건 및 CSV 열은 유지했다. 측정 중 PSS 작업은 기존처럼 해시 timed interval 밖에서 수행한다. 작업 스레드는 유지하고 결과 화면·복사 버튼도 유지했다.

### Android 빌드와 emulator 실행

`scripts/build-android-arm64.sh`, `workers/worker1/android/build-android-arm64.sh`, `workers/worker1/android-runtime/scripts/build-runtime-libs.sh`에서 반복하던 OpenSSL 버전·archive SHA-256 검증·NDK toolchain 초기화·CMake 인자·ELF 검사 절차를 `scripts/android-build-common.sh`로 뽑았다. Baseline JNI와 후보 JNI, arm64-v8a와 x86_64는 각자 source, CMake target, build output을 계속 분리한다. OpenSSL source tree도 Android target별로 분리해 Configure 결과가 ABI 사이에 섞이지 않게 했다.

`run-emulator.sh`의 bounded command, 단계별 제한시간, 종료 진단, APK 사전 업로드 gate와 always-upload 증거 수집은 유지했다. 정적 대조에서 앱이 `Att27Bench` 로그 태그를 쓰는데 수집기가 `Att24Bench`만 확인하는 불일치를 찾아 태그를 맞췄다. 이전 emulator run은 `/dev/kvm` 권한 문제로 앱 설치 전에 끝났으므로 해당 run에서는 앱이 실제로 성공/실패했는지 시험하지 못했다.

### Merkle verifier

공통 자료형·입력 상한·입력 검사·hash/tree 구성은 `merkle_common.py`, 단건 verifier는 `merkle_individual.py`, 공통 경로 verifier는 `merkle_shared_paths.py`, frontier/compact 알고리즘은 `merkle_frontier_verify.py`로 분리했다. 기존 import 경로를 유지하도록 `merkle_frontier.py`를 façade로 두고 기존 함수 및 benchmark에서 사용하던 private helper도 다시 노출한다. 상한 값과 fail-closed 동작, 알고리즘 코드는 변경하지 않았다.

### 삭제·보존 판정

실제 참조를 확인해 공통 빌드 절차만 합쳤다. baseline, archive, rejection experiment, 회차별 코드·측정 CSV·로그·보고서·기존 checksum manifest는 모두 과거 재현 증거로 보존했다. 확실하게 미사용임을 입증한 산출물은 없어서 파일을 삭제하지 않았다. worker1/worker2의 기존 SHA manifest는 각 원래 commit을 가리키는 이력 자료로 유지한다.

## 정리 전후 확인 결과

정리 전과 정리 후에 동일 명령을 별도 임시 복사본에서 실행했다. 시험 결과 파일은 저장소의 기존 원자료를 덮어쓰지 않도록 임시 위치에서 생성했다.

| 시험 | 정리 전 | 정리 후 | 비교 결과 |
|---|---:|---:|---|
| 워커1 C benchmark | 270 data rows | 270 data rows | 모드·record 폭·batch 크기·trial·출력 일치·호출/할당/바이트 수 전부 동일 |
| 워커1 output-staging control | 10 data rows | 10 data rows | 원래 C staging 제어 시험 pass |
| ASan/UBSan self-test | pass | pass | guard 및 digest self-test 통과. LeakSanitizer는 원 실행 환경 제약으로 비활성 상태 |
| 워커2 unittest | 11/11 | 11/11 | 정상·위조·누락·중복·상한 시험 pass |
| 워커2 비교 benchmark | 240 data rows | 240 data rows | 알고리즘/조건/해시 호출·입력량·proof node 관련 값 동일 |
| 워커2 2-7 resource-cap benchmark | 120 data rows | 120 data rows | 정상성·해시 호출·입력 바이트·메모리 측정 행 구조 동일 |

3회 반복의 각 run median끼리 비교한 wall-time 결과:

| 비교 | 정리 전 median | 정리 후 median | 관측 차이 |
|---|---:|---:|---:|
| 워커1 C benchmark 전체 행 중앙값 | 6.425 ms | 6.290 ms | -2.1% |
| 워커2 일반 benchmark 전체 행 중앙값 | 0.928 ms | 0.921 ms | -0.7% |
| 워커2 uncapped 2-7 reference median | 0.592 ms | 0.591 ms | -0.3% |
| 워커2 capped 2-7 verifier median | 0.630 ms | 0.624 ms | -0.8% |

이 값은 동일 Linux 작업공간에서 3회 실행한 탐색용 microbenchmark 중앙값이다. 실행 변동이 있고 통계적 성능 승인으로 볼 수 없다. 알고리즘 입력·호출 수·출력은 같고 알고리즘 본문은 이동 외에 수정하지 않았다. Android JNI/APK 성능, PSS, 전력, 발열은 정리 전후 어느 쪽도 로컬에서 재측정하지 못했다.

## Android 및 완료 판정

이번 실행 환경에 Android SDK, NDK, Gradle, adb가 설치되어 있지 않아 APK를 로컬 생성하거나 설치하지 못했다. 정리 브랜치 커밋 `8c37b861d91b66dd3d8f22aba7e80d02ab917fb7`에서 GitHub Actions를 완료했다.

- Native/Android ABI workflow: 성공. x86_64와 arm64 Linux native 시험, fixed-stride 후보 시험, Android arm64-v8a NDK 교차 빌드가 통과했다.
- Worker2 stateless Merkle workflow: 성공.
- Worker1 Android runtime workflow: APK 조립과 APK 보존 단계 성공. x86_64 emulator 시작 단계에서 `/dev/kvm` 권한이 없어 `adb wait-for-device`가 시간 초과되어 workflow는 실패했다. 앱 설치와 실행은 시작하지 못했다.
- 앱 화면·정확성·저장·계측에 대한 emulator 검증, 실제 Android 기기 검증, 배터리·온도·전력 검증: 미실시.

APK SHA-256: `d1f90fea76d95758adc996a956aec9a4fc7a292a031f509356a0e7f6a776ed21`.

APK와 에뮬레이터 진단은 APK가 만들어진 동일한 commit의 Actions 아티팩트에서 회수했다. 따라서 APK는 정리 브랜치 소스와 일치한다. 에뮬레이터 시험은 실패로 기록하고, 실제 앱 실행/정확성 성공으로 간주하지 않는다.

## 재현 명령

```sh
cd workers/worker1
sh ./run.sh
sh ./run_sanitizers.sh
sh ./run_output_staging_bench.sh

cd ../worker2
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -v test_merkle_frontier.py
PYTHONDONTWRITEBYTECODE=1 python3 benchmark.py
PYTHONDONTWRITEBYTECODE=1 python3 benchmark-2-7.py
```
