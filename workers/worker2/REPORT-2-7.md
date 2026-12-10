# 첨단2-7 워커2 — Merkle verifier 입력 상한

## 적용 범위와 상한

기준 ZIP `첨단2-6.zip` SHA-256은 `d400edab53dc982f72ccbf43a182a1a165a9ebca82ca7120eddcc2b0926281af`; 기준 저장소 commit은 `6abf1e0e0326ee97a5147f476a9b801b9deaaf7c`다. 공개 API의 의미와 정상 proof 계산은 유지하고, 입력 상한을 초과하면 해시 전에 `False`로 fail-closed 한다.

| 제한 | 값 | 선택 근거 |
|---|---:|---|
| 최대 tree size | 65,536 leaves (height 16) | 2-4/2-6 시험 최대 4,096 leaves보다 16배 큰 트리까지 허용 |
| batch / selected indices | 4,096 items | 기존 benchmark의 최대 선택 수 2,048보다 2배 큰 batch 허용 |
| frontier nodes | 65,536 | 4,096 items × 최대 height 16의 보수적 상한 |
| leaf 크기 | item당 1 MiB | 기존 benchmark leaf(46 bytes) 대비 약 22,800배 여유 |
| leaf 총량 | 호출당 16 MiB | 기존 2,048-leaf benchmark 입력 총량 약 92 KiB의 약 178배 |

`verify_individual`, `verify_shared_paths`, `verify_frontier`, `verify_frontier_compact`에 동일 정책을 적용했다. batch/frontier count는 순회·정렬·dict/set 생성 전에 확인한다. leaf 총량은 item 수 상한(4,096) 안에서 누적하며, 각 1MiB leaf의 hashing 전 상한 초과를 거부한다. tree/index의 임의 정밀도 큰 정수는 bit length로 제한 전에 거부한다. 이 상한은 계약된 앱 payload 규격이 아니라 재현된 기존 시험 규모에 근거한 보호 한도다.

## 경계와 fail-closed 정확성

단위시험 11/11 통과 (`tests-2-7.log`). 정확한 최대 tree height, 4,096-item batch, 1MiB leaf, 16MiB aggregate leaf input의 정상 증명을 수락했다. 다음 초과 조건은 모두 거부했고 해당 호출의 `hash_calls`는 0이었다: height 17, batch 4,097, frontier 65,537 nodes, leaf 1MiB+1 byte, aggregate leaf bytes 16MiB+1 byte, 매우 큰 정수 tree/index. 기존 malformed proof, sibling, root, duplicate/missing 검증 시험도 유지했다.

## Baseline 대비 capped 실행

정상 입력 비교는 같은 고정 leaf/root/indices/frontier, 동일 64/256/1024/4096 sizes, contiguous/random/spaced의 50% selection, 5 repetitions을 사용했다. 120개 원시 행은 `results-2-7.csv`, 중앙값/범위 요약은 `benchmark-2-7-console.txt`다. 기준 arm은 2-6의 uncapped verifier 입력 경로를 재현하고, capped arm은 새 public `verify_frontier`를 호출한다. 두 쪽은 같은 proof와 해시 계산을 사용한다.

4096-leaf 대표 결과(5회 median, wall ms, 괄호는 min–max):

| 패턴 | baseline | capped | tracemalloc peak baseline → capped | hash calls |
|---|---:|---:|---:|---:|
| contiguous | 3.493 (3.453–3.845) | 3.854 (3.574–4.213) | 475,090 → 475,122 B | 4,096 |
| random | 5.822 (5.653–6.236) | 6.014 (5.767–6.602) | 891,022 → 891,054 B | 5,548 |
| spaced | 6.854 (6.534–8.284) | 7.488 (7.020–8.754) | 1,002,994 → 1,003,026 B | 6,143 |

12개 조건 모두 hash calls/input bytes가 같았고 peak allocation은 capped 경로가 32 bytes 높았다. capped median wall은 모든 조건에서 +1.29–16.06% 범위였으며 전체 12조건 중앙값 차이는 +6.67%다. 소표본 실행의 빠른 편차도 있으므로 성능 개선이라고 주장하지 않는다. 상한의 목적은 정상 경로 속도/메모리 절감이 아니라 과도한 입력을 hashing 전에 제한하는 것이다. over-limit 요청 시간/RSS는 측정하지 않아 추정값을 만들지 않았다.

첫 비교 실행은 baseline helper가 capped `_valid_index` guard를 공유해 비교 경로가 섞였으므로 폐기했다. baseline에 기존 `0 <= index < size` 경로를 복구한 뒤 단 한 번 최종 benchmark를 실행했다. 폐기 raw/console 파일은 제출본에 포함하지 않는다.

## 재현 파일 및 한계

- `merkle_frontier.py`, `test_merkle_frontier.py`
- `benchmark-2-7.py`, `results-2-7.csv`, `benchmark-2-7-console.txt`, `tests-2-7.log`
- `SHA256SUMS-2-7.txt`

직접 baseline/capped 측정 환경은 Linux x86_64, Python 3.12.16이다. 코드 commit [`264a822`](https://github.com/ljy1217/cheomdan/commit/264a82230ec6219fa5bce092089e4ff8878a2c3a) push 이후 기존 GitHub workflow [48519399381](https://github.com/ljy1217/cheomdan/actions/runs/48519399381)이 x86_64 Linux 및 arm64-linux job 모두 성공했다. 이 자동 workflow는 회귀 검증 및 저장소의 기존 benchmark를 실행했으며, 첨단2-7 raw 비교 CSV의 출처는 아니다. 실제 Android 휴대폰, 전력·발열은 측정하지 않았다. `tracemalloc`은 Python 추적 peak이며 RSS 또는 기기 메모리값이 아니다. 모바일1과 연동하지 않았다. 전용 branch는 `worker2/merkle-resource-caps-2-7`이며 main 및 다른 저장소는 수정하지 않았다.
