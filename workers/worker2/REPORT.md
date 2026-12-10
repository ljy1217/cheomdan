# 첨단2-3 워커2 실험 결과: 무상태 Merkle multiproof frontier

## 판정

RFC 9162 Merkle inclusion hashing을 유지하면서 한 배치의 여러 leaf 증명에서 중복 ancestor 계산을 한 번으로 합치는 후보를 구현했다. 개별 경로 baseline보다 hash call이 모든 실행 조합에서 감소했고, 모든 측정 조합에서 중앙 wall time도 baseline보다 낮았다. 따라서 계산 절감 자체는 입증됐다.

다만 frontier multiproof는 검증 중 임시 메모리를 더 쓴다. full-path batch comparator와의 시간 우열은 위치 분포와 실행 환경에 따라 다르다. 이 host run에서는 4,096-leaf random 입력에서 full-path batch가 약간 더 빨랐고 spaced input에서 frontier가 더 빨랐다. GitHub ARM64 run에서는 random frontier가 full-path보다 약간 빨랐고 spaced frontier가 느렸다. 모든 용도에 기본 채택할 수 있는 결과는 아니다. 추가 Android 메모리·전송 시험 후보로 보존하고, 현재 운영 적용은 승인하지 않는다. 어떤 노드도 요청 간 캐시하지 않는다.

## 표준 및 검증 모델

입력의 leaf/node hash 형식은 IETF [RFC 9162 §2.1](https://www.rfc-editor.org/rfc/rfc9162.html#section-2.1)의 Certificate Transparency Merkle Tree를 따른다. leaf는 `SHA-256(0x00 || data)`, internal node는 `SHA-256(0x01 || left || right)`로 계산한다. 외부 proof 직렬화 규격은 새로 만들지 않았다. 이 실험은 RFC tree 중 완전한 2의 거듭제곱 leaf count만 대상으로 한다. leaf 수가 비정수 power-of-two인 RFC 트리 분할은 구현하지 않았다.

세 검증기는 같은 root와 같은 `expected_indices`/leaf-data 집합으로 호출된다.

1. `verify_individual`: 각 leaf의 표준 개별 audit path를 처음부터 root까지 독립 검증한다.
2. `verify_shared_paths`: 같은 개별 경로 입력을 받되 호출 내에서 활성 node들을 level별로 묶어 공통 ancestor를 한 번만 해시한다. 공유되는 sibling 값이 proof마다 다르면 거부한다.
3. `verify_frontier`: 모든 개별 경로 대신 선택된 leaf와 중복 없는 boundary sibling frontier만 입력받아 각 parent를 한 번 계산한다.

근사 자료구조, TTL, 캐시, 전역 state는 없다. batch별 map/set은 함수 로컬 변수로 만들어 반환 전 폐기한다. frontier 검증은 caller가 별도로 기대하는 `expected_indices`를 필수 입력으로 받고, 증명 안의 실제 leaf index 집합이 완전히 같은지 먼저 검사한다. 이를 생략하면 공격자가 요청 leaf를 빼고 그 subtree hash를 boundary sibling으로 넣어도 root를 계산할 수 있으므로 승인하지 않는다.

## 오류 및 위조 처리

[`test_merkle_frontier.py`](test_merkle_frontier.py)는 같은 leaf 집합/root가 세 방식에서 검증되는지 확인하고 다음 입력을 거부하는지 시험한다: `None`/잘못된 객체, None 또는 list siblings, 잘못된 field shape, 잘못된 leaf/sibling hash, 공통 경로에 서로 다른 sibling 충돌, 누락/추가/중복 frontier node, 기대 leaf index 누락, 중복 index, 음수/범위 초과/bool index, 잘못된 tree size, path 길이 불일치. 단일 leaf tree도 시험했다. malformed proof는 예외 대신 `False`를 반환한다.

## 실행 결과

실험은 power-of-two tree size `64, 256, 1024, 4096` (height `6, 8, 10, 12`)와 선택 leaf 수 `n/2`에서 실행했다. 배치 위치는 첫 절반 연속(contiguous), 고정 seed random, 균등 spaced 세 패턴이다. 각 설정은 3회 실행하고 method 순서를 매회 섞었다. tree construction, proof generation, frontier generation은 측정 구간 밖이다. 각 방식에는 같은 leaves/proofs/root가 들어간다.

| leaves / height | 위치 | 선택 수 | 방식 | 중앙 wall ms | 중앙 CPU ms | 중앙 SHA-256 calls | hash 입력 bytes | frontier sibling 수 | 임시 peak bytes |
|---:|---|---:|---|---:|---:|---:|---:|---:|---:|
| 4096 / 12 | contiguous | 2048 | 개별 경로 | 83.317 | 83.323 | 26,624 | 1,693,696 | 1 | 1,016 |
| 4096 / 12 | contiguous | 2048 | 공통 경로 묶음 | 33.710 | 33.713 | 4,096 | 229,376 | 1 | 548,386 |
| 4096 / 12 | contiguous | 2048 | frontier multiproof | 23.891 | 23.896 | 4,096 | 229,376 | 1 | 475,090 |
| 4096 / 12 | random | 2048 | 개별 경로 | 83.504 | 83.510 | 26,624 | 1,693,696 | 1,453 | 1,016 |
| 4096 / 12 | random | 2048 | 공통 경로 묶음 | 46.148 | 46.144 | 5,548 | 323,756 | 1,453 | 670,150 |
| 4096 / 12 | random | 2048 | frontier multiproof | 48.746 | 48.750 | 5,548 | 323,756 | 1,453 | 891,086 |
| 4096 / 12 | spaced | 2048 | 개별 경로 | 95.357 | 95.299 | 26,624 | 1,693,696 | 2,048 | 1,016 |
| 4096 / 12 | spaced | 2048 | 공통 경로 묶음 | 58.485 | 58.491 | 6,143 | 362,431 | 2,048 | 696,890 |
| 4096 / 12 | spaced | 2048 | frontier multiproof | 52.842 | 52.848 | 6,143 | 362,431 | 2,048 | 1,003,058 |

가장 큰 tree에서 frontier와 full-path batch의 SHA-256 작업량은 같았다. 둘 다 선택된 ancestor를 공유해서 해시한다. Frontier의 추가 이득은 proof sibling 중복을 제거하는 전송 포맷이다. 4096-leaf contiguous 요청은 개별 sibling 24,576개(786,432 digest bytes) 대신 frontier sibling 1개(32 digest bytes)를 쓴다. random은 24,576개 대신 1,453개(46,496 digest bytes), spaced는 24,576개 대신 2,048개(65,536 digest bytes)다. 이 수치는 digest payload만 센 것이며 proof 직렬화 길이나 네트워크 packet 크기 측정은 아니다.

4096-leaf에서 frontier의 개별 경로 대비 해시 감소는 contiguous 84.6%, random 79.2%, spaced 76.9%였다. 측정 시간도 이 3개 패턴에서 각각 71.3%, 41.6%, 44.6% 낮았다. 반면 frontier는 random에서 동일 hash 수인 full-path batch보다 느리고 peak memory도 컸다. 이는 frontier를 모든 입력에 일률 적용할 이유가 없음을 보여준다. smaller sizes와 모든 원시 반복값은 [`results.csv`](results.csv)에 있다.

메모리 값은 Python `tracemalloc`이 verifier 실행 중 추적한 임시 peak다. root/tree, proof objects, benchmark setup은 계측 시작 전에 존재한다. 해시 호출의 payload bytes와 `hash_payload_allocations`는 명시적으로 기록했지만 Python 전체 객체 할당 수를 센 것은 아니다. wall/CPU 결과는 이 장비에서 계측한 Python host 값이며, ARM/모바일 성능 예측이 아니다.

## 재실행

```bash
cd workers/worker2
python test_merkle_frontier.py
python benchmark.py
```

마지막 실행: Python 3.12 환경, unittest `Ran 7 tests ... OK`, benchmark exit code 0. [`tests-console.txt`](tests-console.txt)와 [`benchmark-console.txt`](benchmark-console.txt)는 실행 로그다. Android/NDK/ARM64, 배터리, 발열, RSS, 네트워크 전송, 불규칙 leaf count, 실제 로그 시스템 장애 주입은 미실시다. 생산 적용 전에는 표준의 임의 tree size 처리, proof wire encoding, expected index 전달 주체, 동시성 및 모바일 메모리 압박을 별도로 검증해야 한다.

## 감독관 독립 재시험 및 GitHub Actions

감독관은 별도 임시 사본에서 `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -v test_merkle_frontier.py`와 `PYTHONDONTWRITEBYTECODE=1 python3 benchmark.py`를 다시 실행했다. 7개 테스트가 통과했고 108개 표본 행(4 tree sizes × 3 position patterns × 3 repetitions × 3 methods)이 생성됐다.

Worker2 브랜치 `worker2/shared-frontier`, 시험 대상 커밋 `7d52cc829616ed9ba5d3b521124d817971d846ea`, [GitHub Actions 실행](https://github.com/ljy1217/cheomdan/actions/runs/48468573430)은 x86_64 및 `aarch64` Linux runner에서 모두 성공했다. 각 runner에서 7개 오류·정확성 테스트와 108개 조합을 실행했다. 4,096-leaf 시험의 중앙 wall time(ms)은 다음과 같다.

| 위치 분포 | runner | 개별 증명 | 공통 경로 묶음 | frontier |
|---|---|---:|---:|---:|
| 연속 | x86_64 | 75.387 | 29.774 | 21.246 |
| 무작위 | x86_64 | 76.259 | 42.061 | 40.369 |
| 균등 간격 | x86_64 | 75.016 | 44.268 | 46.859 |
| 연속 | ARM64 Linux | 115.786 | 43.866 | 31.903 |
| 무작위 | ARM64 Linux | 117.212 | 60.573 | 60.051 |
| 균등 간격 | ARM64 Linux | 116.843 | 64.915 | 70.135 |

두 Linux runner에서도 frontier와 shared-path는 모든 입력에서 동일한 leaf set/root를 검증했고 개별 경로보다 해시 호출이 줄었다. 측정·검증한 원시 CSV는 `results/github-ci-x86.csv` 및 `results/github-ci-arm64.csv`다. 이는 hosted Linux/Python 결과다. Android NDK, Android 앱/기기, 통신량·실제 전력·온도 시험은 하지 않았다.

독립 재시험과 Actions가 모두 통과했지만, 판정은 **조건부 실험 후보**다. 측정한 complete power-of-two trees와 선택 패턴 밖에서의 우위는 확인되지 않았다. frontier의 높은 임시 메모리 비용, 임의 leaf 수 처리와 wire format 부재 때문에 운영 채택을 승인하지 않는다.
