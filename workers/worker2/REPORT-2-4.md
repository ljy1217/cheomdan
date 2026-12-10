# 첨단2-4 워커2 보고서 — 메모리 절감 frontier 후보

## 목표와 판정

첨단2-3의 `verify_frontier`가 매 호출마다 사용하는 `set`/`dict` 임시 구조를 sorted-array/two-way-merge 후보로 교체해 peak temporary memory를 줄이는 실험이다. 이전 알고리즘은 비교 대상으로 유지했고 캐시·전역 상태·정확성 완화는 추가하지 않았다.

로컬 x86_64 시험에서 후보는 12개 입력 조합 모두 기존 frontier보다 `tracemalloc` peak를 낮췄다(3.0–59.3% 감소). SHA-256 호출 수와 입력 바이트 수는 기존 frontier와 같았고 정확성·오류 시험을 통과했다. 그 대신 중앙 실행 시간은 4.8–34.8% 느렸다. 따라서 전면 교체나 모바일 운영 채택은 권고하지 않는다. 메모리 상한이 우선인 선택 실행 경로의 추가 검토 후보로만 남긴다. ARM64 hosted CI 결과는 아래에서 독립 확인 후 추가한다.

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

## 정확성·보안 및 한계

측정된 각 method는 같은 leaves, root, expected indices를 입력받는다. 후보가 매회 `True`를 내고 hash count/input bytes가 기존 frontier와 같다. 단위시험은 malformed proof, sibling 개수/좌표, duplicate/missing/extra, wrong root와 index 입력을 거부한다. 후보는 지원 범위를 확장하지 않으며 기존의 complete power-of-two trees만 처리한다.

ARM64 Linux Actions 결과, commit 및 실행 링크는 supervisor addendum에서 확인한다. 실제 휴대폰·Android·wire bytes·네트워크·RSS·배터리·전력·열·동시 실행은 미실시다. 적은 임시 메모리의 대가로 늘어난 시간은 업무 조건에 따라 불리할 수 있다. 보안상 검증 작업은 생략하지 않는다.

## 라이선스·재사용

새 구현과 시험은 Python 표준 라이브러리만 사용한다. 새 외부 source copy/dependency는 추가하지 않았다. 첨단 저장소 전체에 explicit license는 설정되어 있지 않으며, 재사용 허가 완료로 표시하지 않는다. Merkle 입력/트리 형식은 기존 RFC 9162-style 실험 범위에서 바꾸지 않았다.

## 채택 판단

메모리 절감은 로컬 x86_64에서 입증됐지만 실행 시간은 더 느리다. ARM64 hosted runner에서 재현 여부 확인 후에도 휴대폰 결과로 일반화하지 않는다. production 기본 경로로 승격하지 않으며, 최고 책임자의 검토 전에는 기존/신규 경로 모두 운영에 합치지 않는다.
