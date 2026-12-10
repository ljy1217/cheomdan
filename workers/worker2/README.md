# 첨단2 워커2 Merkle 검증 연구

## 현재 구조

- `merkle_common.py`: proof 자료형, 입력 상한, 공통 입력 검사, 해시 및 시험 트리 생성.
- `merkle_wire.py`: canonical A2MF byte framing, wire byte cap, immutable input parsing, zero-copy leaf views.
- `merkle_individual.py`, `merkle_shared_paths.py`, `merkle_frontier_verify.py`: 알고리즘별 검증 실행.
- `merkle_frontier.py`: 기존 import 경로를 유지하는 호환 façade. benchmark와 과거 스크립트의 호출 계약을 보존한다.
- `test_merkle_frontier.py`: 현재 지원 API의 정상·오류·입력 상한·wire parser 회귀 검증. 폐기된 streaming 후보를 import하거나 실행하지 않는다.
- `benchmark.py`, `benchmark-2-6.py`, `benchmark-2-7.py`: 실험별 고정 조건과 재현 측정. 과거 데이터와 조건이 달라 하나로 덮어쓰지 않는다.
- `benchmark-2-9.py`: 기존 uncapped reference와 현재 제한 verifier를 같은 proof에서 비교하고 `results-2-9.csv`에 별도 저장한다.
- `benchmark-2-10.py`: bounded copy decoder와 zero-copy decoder를 동일한 `verify_frontier_compact` 검증기로 비교한다. 두 decoder의 tree/leaf 형식 검사와 정상·손상 verdict parity를 먼저 확인한다. 기본 출력은 기존 `results-2-10/`이며, 2-11 CI는 `--output results-2-11/merkle-wire-benchmark.csv`를 지정해 이전 결과를 보존한다.

### 자원 상한의 계산

- tree size ≤ 65,536 이므로 proof 높이 ≤ 16이다.
- proof item 수 ≤ 4,096, leaf당 ≤ 1 MiB, 호출당 leaf 합계 ≤ 16 MiB다.
- individual path proof payload는 leaf와 최대 16개의 32-byte sibling을 합쳐 최대 1 MiB + 512 bytes다.
- batch path proof payload는 16 MiB leaf 합계 + 4,096 × 16 × 32 sibling bytes 이내다.
- frontier payload는 16 MiB leaf 합계 + 65,536 × 32 digest bytes 이내다.
- 각 검증기의 해시 호출은 leaf당 한 번과 각 레벨의 parent 계산으로 제한되며, 보수적 호출 상한은 4,096 × (16 + 1) = 69,632회다.

proof 바이트 수는 API가 받는 이미 생성된 Python 객체의 논리 payload 기준이며, Python tuple/bytes 객체 오버헤드는 포함하지 않는다. 이 모듈은 raw proof decoder가 아니므로 호출자가 proof 객체를 만들기 전에 메모리 할당을 제한하지는 못한다. 검증기는 기존 개수·길이·형식 검사를 해시 전에 실행한다.

이 디렉터리는 실험 코드다. 서비스/운영 verifier로 승인된 코드가 아니다. 현재 wire byte API는 bounded parser 뒤에 기존 compact verifier를 사용한다. 폐기된 streaming 후보는 `experiments/`에 보존하며 현재 verifier와 CI 테스트에서 분리한다. 수동 비교가 필요할 때만 worker2 디렉터리에서 `python3 experiments/check_rejected_hash_streaming.py`를 실행한다.

## 이력 보존

`REPORT-2-4.md`, `REPORT-2-6.md`, `REPORT-2-7.md`, 버전별 `SHA256SUMS-*`, CSV·로그는 해당 회차 재현 증거로 보존한다. 새 측정은 이 파일을 덮어쓰지 말고 새 실행 결과로 분리한다.

## 첨단2-4 이력

## 기술 상태

- 기준 비교기: `verify_individual`, `verify_shared_paths`, `verify_frontier`는 비교 기준 구현이다. 이 실험은 이 중 어느 것도 신규 운영 승인 기술로 승격하지 않는다.
- 실험 후보: `verify_frontier_compact`는 임시 메모리 감소와 실행 시간 저하가 같이 관찰되어 운영 적용을 보류한다.
- 이전 반복 증거 캐시 연구는 종료되었으며 이 패키지에 새 cache implementation은 없다.
- 모바일1 원본에 연동하거나 수정하지 않았다.

## 재현에 필요한 파일

- `merkle_frontier.py`: 비교기 및 compact 후보의 실제 구현
- `test_merkle_frontier.py`: 정확성·오류 입력 검사
- `benchmark.py`: 고정 입력과 반복 조건의 비교 도구
- `results-2-4-local-x86.csv`, `github-ci-x86.csv`, `github-ci-arm64.csv`: 실제 원시 측정값
- `tests-2-4-local.log`, `benchmark-2-4-local-console.txt`: 최종 local 실행 증거
- `REPORT-2-4.md`, `SHA256SUMS-2-4.txt`: 결과·한계·무결성 기록

원본 실행 명령은 `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -v test_merkle_frontier.py` 및 `PYTHONDONTWRITEBYTECODE=1 python3 benchmark.py`다. 첨단2-4 최종 CI run은 [48492334060](https://github.com/ljy1217/cheomdan/actions/runs/48492334060)이다. 첨단2-5 정리 작업에서는 재실행하지 않았다.

## Bounded serialized proof input (2-10)

`verify_frontier_bytes` accepts the canonical immutable `A2MF` v1 proof encoding. It checks the total wire-byte bound and every count/length before creating entry containers. Leaf payloads are read-only memory views into the original bytes; they are not copied into a second leaf buffer. Frontier digests are fixed 32-byte values and existing tree, leaf, batch, and frontier limits remain authoritative. Parsing rejects unknown versions, nonzero reserved bytes, truncation, excess bytes, and excessive counts.

Encoding: 16-byte header (`A2MF`, version 1, 3 zero reserved bytes, big-endian tree size and leaf count); each leaf is big-endian index and byte length followed by bytes; a big-endian frontier count follows, then each frontier item is big-endian 16-bit level, 32-bit index, and 32-byte digest.
