# 첨단2-6 워커2 — SHA-256 payload assembly 병목 실험

## 판정

기준 frontier verifier의 도메인 구분 입력을 `b"\x00" + leaf` 및 `b"\x01" + left + right`로 합치는 바이트 payload 임시 할당을 한 가지 병목 후보로 선정했다. 이 경로는 leaf/node hash마다 payload 바이트를 생성한다. 후보는 같은 바이트열을 `hashlib.sha256().update()`에 순차 전달해 payload 결합을 피한다.

정확성은 기준과 동일했다. 8개 단위 시험이 통과했고, 정상 proof, 잘못된 root, 누락/중복 frontier, 누락 leaf, 잘못된 tree size에 대해 기준과 후보가 같은 결과를 냈다. 두 방식은 SHA-256 호출 수와 입력 바이트 수도 동일했다.

성능 개선은 없어 후보를 폐기한다. 12개 size/pattern 중 11개에서 median wall time이 느렸다. 한 예외인 256-leaf random 조건에서는 후보가 16.34% 빨랐지만, 나머지 조건으로 일반화하지 않는다. `tracemalloc` peak 감소는 0–1.255%로 작았고 12개 중 2개 조건은 감소가 없었다. 따라서 candidate는 `experiments/rejected_hash_streaming.py`에 거부 근거와 함께 격리했고, production API에는 추가하지 않았다. 이전 compact frontier와는 다른 payload assembly 후보이며 이름만 바꾼 재시도가 아니다.

## 같은 조건 비교

- 입력: 같은 고정 leaf 배열, Merkle root, leaf index 집합, FrontierProof
- tree size: 64, 256, 1024, 4096; contiguous, seeded-random, spaced 각 50% leaf 선택
- 반복: 각 조합/방식 5회, 실행 순서는 고정 seed로 섞음
- 측정: wall time, thread CPU time, `tracemalloc` peak, hash calls, SHA input bytes, payload allocation counter
- 정확성: 두 verifier 모두 같은 root 검증; 단위시험은 malformed proof도 양쪽 거부 확인
- 공정성: 두 방식은 같은 private frontier validation/reduction core를 호출하며 hash 함수 인자만 다르다. 따라서 wrapper와 validation 비용은 두 arm에 공통이다. 아래 절대 시간은 이전 2-4 보고서의 별도 harness와 직접 비교하지 않는다.
- 환경: Linux x86_64, Python 3.12.16. 실제 ARM64·Android·전력·열 시험은 미실시

4096-leaf 중앙값과 5회 wall 범위:

| 선택 패턴 | 기준 wall ms (범위) | streaming 후보 wall ms (범위) | 기준 peak B | 후보 peak B | hash calls |
|---|---:|---:|---:|---:|---:|
| contiguous | 3.622 (3.380–4.187) | 3.828 (3.637–3.897) | 475,090 | 474,960 | 4,096 |
| random | 5.973 (5.680–6.359) | 6.205 (6.143–10.803) | 891,022 | 890,990 | 5,548 |
| spaced | 6.319 (6.103–6.769) | 6.433 (6.298–6.595) | 1,002,994 | 1,002,864 | 6,143 |

256-leaf random은 예외로 기준 0.394 ms (0.309–0.467), streaming 0.330 ms (0.320–0.396)였다. 그 조건의 `tracemalloc` peak는 양쪽 모두 47,670 B였다. 전체 12개 조건 raw rows는 `results-2-6.csv`에 있다. wall 값은 Python 프로세스 계측으로, 기기 전력/발열 지표가 아니다.

## 코드와 검증

- `merkle_frontier.py`: 기존 검증 규칙을 유지하며 hash 함수 인자를 받는 private core로 정리; 공개 기준 함수는 기존 concatenation hash를 호출한다.
- `experiments/rejected_hash_streaming.py`: 같은 core에서 streaming payload 후보를 호출한다. 본문 알고리즘은 원시 측정 이후 별도 거부 실험 파일로 이동했으며 SHA 입력 구성/검증 로직은 바뀌지 않았다.
- `test_merkle_frontier.py`: 기준/candidate 결과 parity 및 malformed proof 거부 추가.
- `benchmark-2-6.py`, `results-2-6.csv`, `benchmark-2-6-console.txt`: 한 번 실행한 paired 측정과 원시 자료.
- `tests-2-6.log`: 최종 단위 시험 로그(8/8).

실행 명령:

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -v test_merkle_frontier.py
PYTHONDONTWRITEBYTECODE=1 python3 benchmark-2-6.py
```

이번 직접 비교는 x86_64 컴퓨터 시험이다. 코드 commit [`89e846c`](https://github.com/ljy1217/cheomdan/commit/89e846c0d3990a9abcc6d5693b64ae6dee1d43d4) 이후 기존 branch workflow가 자동 실행되어 [run 48512813768](https://github.com/ljy1217/cheomdan/actions/runs/48512813768)이 성공했다. 이 자동 회귀 run은 `benchmark-2-6.py` 원시 측정값의 출처가 아니다. 해당 값은 앞서 표기한 단일 x86_64 direct benchmark에서 생성됐다. 실제 휴대폰 실행은 미실시다. 저장소 branch는 `worker2/merkle-bottleneck-2-6`; 기준 branch `worker2/att2-5-cleanup`의 시작 commit은 `3a2e791824c0b2cb221215dc44031fe5d151273c`다. 기준 ZIP `첨단2-5.zip` SHA-256은 `844c1727e339bba7441874158d2ebe1cede722cdf2bf506bf8b49f0f865216db`다. 모바일1과 연동하지 않았다.
