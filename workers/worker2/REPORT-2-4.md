# 첨단2-4 워커2 보고서 — 메모리 절감 frontier 후보

## 목표와 판정

첨단2-3의 `verify_frontier`가 매 호출마다 사용하는 `set`/`dict` 임시 구조를 sorted-array/two-way-merge 후보로 교체해 peak temporary memory를 줄이는 실험이다. 이전 알고리즘은 비교 대상으로 유지했고 캐시·전역 상태·정확성 완화는 추가하지 않았다.

로컬 x86_64와 hosted Linux ARM64/x86_64 시험에서 후보는 12개 입력 조합 모두 기존 frontier보다 `tracemalloc` peak를 낮췄다(3.0–59.3% 감소). SHA-256 호출 수와 입력 바이트 수는 기존 frontier와 같았고 정확성·오류 시험을 통과했다. 그 대신 후보는 대체로 느렸다. 따라서 전면 교체나 모바일 운영 채택은 권고하지 않는다. 메모리 상한이 우선인 선택 실행 경로의 검토 후보로만 남긴다.

## 변경 범위

- 새 함수: `verify_frontier_compact` — 선택 leaf/frontier 좌표를 검증한 뒤 정렬 목록의 level별 병합으로 parent digest를 계산한다. 함수 본문에서 `set`/`dict`를 만들지 않는다.
- 기존 `verify_frontier`, `verify_shared_paths`, `verify_individual`는 변경하지 않고 comparator로 유지한다.
- 단위 시험에 compact 후보의 정상/오류 조건을 추가했다. 포함 내용: wrong root, 누락/추가/중복 sibling, 누락 leaf, duplicate index, malformed type/hash, 잘못된 tree size/좌표, expected-index type/중복/순서, single leaf, metrics 동일성.
- `benchmark.py`: x86/ARM64용 동일 입력 4 sizes × 3 patterns × 5 repeats × 4 methods = 240 raw rows. 측정 순서는 repeat마다 섞는다. warm-up 수행. wall/CPU 계측과 memory tracing을 별도 replay로 분리했다.
- workflow는 정확한 저장소 ID 검사와 x86_64/ARM64 Linux native runner를 사용한다. 유료 runner, 신규 외부 Python 의존성, Android·전력 코드는 없다.

## 실행 환경 및 재시험

로컬 실행: x86_64, Python 3.12.16. `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -v test_merkle_frontier.py` — 7 tests 통과. `PYTHONDONTWRITEBYTECODE=1 python3 benchmark.py` — 240/240 결과 정상, 원시값은 `results-2-4-local-x86.csv`에 저장.

첫 benchmark 계측은 `tracemalloc`을 wall/CPU timing 구간 안에서 켜고 있어 시간 결과를 오염시킬 수 있었다. 그 실행의 시간 수치는 판정에 사용하지 않았다. 측정 루틴을 수정해 warm-up을 넣고 timing과 memory를 분리 측정했다. 감독관 검토에서 expected index 정렬 전에 요소 유효성 검사를 해야 한다는 fail-closed 결함도 발견되어 고쳤고, mixed int/string, bool, object 입력 거부 시험을 추가했다. 이 최종 코드로 단위 시험과 clean benchmark를 한 번 실행했다. 최종 원시값만 CSV에 기록했다.

## 로컬 x86_64 비교 — 4096 leaves, median of 5

| 위치 | 방식 | wall ms | wall 범위 ms | CPU ms | peak bytes | hash calls |
|---|---|---:|---:|---:|---:|---:|
| contiguous | 기존 frontier | 3.625 | 3.463–4.583 | 3.624 | 475,090 | 4,096 |
| contiguous | compact 후보 | 4.642 | 4.497–5.156 | 4.642 | 460,902 | 4,096 |
| random | 기존 frontier | 6.929 | 5.919–9.448 | 6.928 | 891,022 | 5,548 |
| random | compact 후보 | 7.259 | 6.831–9.267 | 7.257 | 554,841 | 5,548 |
| spaced | 기존 frontier | 7.381 | 6.874–8.360 | 7.380 | 1,002,994 | 6,143 |
| spaced | compact 후보 | 8.545 | 7.877–9.787 | 8.545 | 645,190 | 6,143 |

모든 sizes/patterns에서 peak 감소는 3.0–59.3%, wall time 증가는 4.8–34.8%다. 실제 비교 수치는 `results-2-4-local-x86.csv` 및 `benchmark-2-4-local-console.txt`에서 확인한다. memory 수치는 Python `tracemalloc`의 verifier 임시 할당 추적치이며 RSS나 휴대폰 메모리가 아니다.

## Hosted CI 독립 실행 결과

검증 저장소는 `ljy1217/cheomdan` (GitHub repository ID `1490726044`)이다. 전용 브랜치 `worker2/compact-frontier-2-4`의 코드 커밋은 [`a37e38d`](https://github.com/ljy1217/cheomdan/commit/a37e38df0cb15c8f70d519b3d01926a206fad22d)이며, hosted workflow 실행 [48492334060](https://github.com/ljy1217/cheomdan/actions/runs/48492334060)은 x86_64와 ARM64 Linux 두 job 모두 성공했다. 각 job은 고정 seed로 64/256/1024/4096 leaves × contiguous/random/spaced × 5 repetitions × 4 methods의 240개 원시 행을 만들었다. CI 원시 자료는 `github-ci-x86.csv`, `github-ci-arm64.csv`다.

4096 leaves 결과(각 값은 5회 median, 괄호는 min–max wall ms):

| Runner / 입력 | 방식 | wall ms (범위) | CPU ms median | peak bytes | hash calls |
|---|---|---:|---:|---:|---:|
| ARM64 / contiguous | frontier | 4.854 (4.852–4.885) | 4.854 | 475,090 | 4,096 |
| ARM64 / contiguous | compact | 5.650 (5.615–5.691) | 5.650 | 460,902 | 4,096 |
| ARM64 / random | frontier | 7.930 (7.848–8.065) | 7.932 | 891,022 | 5,548 |
| ARM64 / random | compact | 9.179 (9.131–11.337) | 9.181 | 554,841 | 5,548 |
| ARM64 / spaced | frontier | 8.676 (8.611–8.749) | 8.678 | 1,002,994 | 6,143 |
| ARM64 / spaced | compact | 10.129 (10.079–10.259) | 10.131 | 645,190 | 6,143 |
| x86_64 / contiguous | frontier | 5.317 (5.227–5.560) | 5.316 | 475,090 | 4,096 |
| x86_64 / contiguous | compact | 6.194 (6.096–6.278) | 6.192 | 460,902 | 4,096 |
| x86_64 / random | frontier | 8.468 (8.247–8.920) | 8.466 | 891,022 | 5,548 |
| x86_64 / random | compact | 9.877 (9.725–12.894) | 9.877 | 554,841 | 5,548 |
| x86_64 / spaced | frontier | 9.559 (9.060–9.860) | 9.558 | 1,002,994 | 6,143 |
| x86_64 / spaced | compact | 10.831 (10.765–12.198) | 10.830 | 645,190 | 6,143 |

모든 크기와 패턴을 합한 hosted CI에서 peak 감소 범위는 2.99–59.25%였다. ARM64 12/12 조건에서 후보 wall 중앙값은 기존 대비 7.97–16.75% 느렸다. x86_64는 12개 중 11개가 느렸고, 64-leaf random 조건에서만 5.05% 빨랐다. 전체 x86_64 시간 차이는 -5.05%부터 +17.30%까지였다. 이 결과는 Linux hosted runner의 Python 할당 추적과 시간 값이며 휴대폰 성능으로 일반화하지 않는다.

## 실패 및 재시험 기록

- 초기 local benchmark는 timing 구간 중 `tracemalloc`을 활성화해 시간 수치를 오염시킬 수 있어 폐기했다. 계측 구간을 분리하고 warm-up을 적용한 뒤 final clean run 1회만 수행했으며, 폐기한 수치는 최종 판정/CSV에 포함하지 않았다.
- 코드 검토에서 expected index 정렬 전에 원소 형식을 검증하지 않아 혼합 타입이 예외를 일으킬 수 있는 결함이 발견됐다. 정렬 전 `_valid_index` guard를 넣고 `(0, "bad")`, `bool`, `object()` 거부 시험을 추가했다. 수정 후 최종 local unit/benchmark 실행과 CI를 통과했다.
- 이후 재시도나 benchmark 반복은 하지 않았다. CI에서 실패한 job은 없었다.

## 정확성·보안 및 한계

측정된 각 method는 같은 leaves, root, expected indices를 입력받는다. 후보가 매회 `True`를 내고 hash count/input bytes가 기존 frontier와 같다. 단위시험은 malformed proof, sibling 개수/좌표, duplicate/missing/extra, wrong root와 index 입력을 거부한다. 후보는 지원 범위를 확장하지 않으며 기존의 complete power-of-two trees만 처리한다.

실제 휴대폰·Android·wire bytes·네트워크·RSS·배터리·전력·열·동시 실행은 미실시다. 적은 임시 메모리의 대가로 늘어난 시간은 업무 조건에 따라 불리할 수 있다. 보안상 검증 작업은 생략하지 않는다.

## 라이선스·재사용

새 구현과 시험은 Python 표준 라이브러리만 사용한다. 새 외부 source copy/dependency는 추가하지 않았다. 첨단 저장소 전체에 explicit license는 설정되어 있지 않으며, 재사용 허가 완료로 표시하지 않는다. Merkle 입력/트리 형식은 기존 RFC 9162-style 실험 범위에서 바꾸지 않았다.

## 채택 판단

메모리 절감은 로컬 x86_64 및 Linux hosted ARM64/x86_64에서 입증됐지만 후보는 대부분 느리다. 운영 적용을 승인하지 않고 production 기본 경로로 승격하지 않는다. 이 워커의 실험 결론은 메모리 상한이 핵심인 제한 조건에서 별도 평가할 만한 후보라는 데 그친다.

## 첨단2-5 정리 이력

이 정리 작업은 기준 ZIP `첨단2-4.zip` (SHA-256 `d2ed7df730003a78357c21277b62f29cae897cb7b377b392dd08cf450ee5a9c7`)을 기준으로 했다. 문서와 과거 중복 산출물만 정리했으며 코드, 알고리즘, raw measurements는 수정하지 않았다. 시험 및 CI는 다시 실행하지 않았다.

기준으로 보존한 기술은 `verify_individual`, `verify_shared_paths`, `verify_frontier` 비교 구현이다. 이들은 측정 비교 기준이며 이 작업에서 새 운영 승인 판정을 받지 않았다. `verify_frontier_compact`는 2-4 실험 후보로 유지하되 실행 시간 악화 때문에 운영 적용 보류 상태다. 종료된 반복 증거 캐시 연구는 이 브랜치에 포함하지 않는다.

변경 목록:

- `workers/worker2/README.md`: 기준 비교기와 실험 후보의 상태, 재현 필요 파일을 구분해 기술.
- `workers/worker2/REPORT-2-4.md`: 이 정리 기록, 보존 근거, 모바일1 미연동을 추가.
- `workers/worker2/SHA256SUMS-2-4.txt`: 유지 파일과 workflow의 root-relative SHA-256 목록으로 갱신.

삭제 목록—이전 2-3 작업에서 남은 중복 산출물이며 2-4 재현에 필요하지 않음:

- `workers/worker2/REPORT.md`
- `workers/worker2/SHA256SUMS`
- `workers/worker2/benchmark-console.txt`
- `workers/worker2/results.csv`
- `workers/worker2/tests-console.txt`

보존 목록—독립 재현·감사를 위해 필요한 실제 코드와 2-4 증거:

- `workers/worker2/merkle_frontier.py`, `test_merkle_frontier.py`, `benchmark.py`
- `workers/worker2/results-2-4-local-x86.csv`, `github-ci-x86.csv`, `github-ci-arm64.csv`
- `workers/worker2/tests-2-4-local.log`, `benchmark-2-4-local-console.txt`
- `workers/worker2/README.md`, `REPORT-2-4.md`, `SHA256SUMS-2-4.txt`
- `.github/workflows/worker2-ci.yml` 및 2-4 Actions run 48492334060 링크

첨단2-4의 원시 결과와 출처는 유지했다. 이 실험은 모바일1과 연동되지 않았으며 모바일1 원본도 접근·수정하지 않았다.
