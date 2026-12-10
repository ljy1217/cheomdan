# 첨단2-2 · 워커2 결과

## 판정

적응형 후보를 실험 코드로 구현했지만 운영 채택은 **불승인**한다. 적응형 방식은 중복률 75%와 100%에서 직접 검증보다 빨랐고, 0%부터 50%까지는 직접 검증보다 느렸다. 모든 중복률에서 간이 eager 캐시보다도 느렸다. 새로운 후보의 일반 작업 우수성은 입증되지 않았다.

모든 수치는 이 실행 환경의 단일 스레드 Python 3.12.16 및 `cryptography 50.0.0` 컴퓨터 시험이다. ARM64 휴대폰, Android NDK, 소비전력, 발열, 통신, 저장장치 영향은 시험하지 않았다. 배터리 또는 휴대폰 성능 수치로 해석하면 안 된다.

## 기존 첨단2-1 코드의 비용 분석

기준 코드는 `첨단2-1.zip` 내부 `모바일2-1/worker2/scoped_verification_cache.py`를 읽기 전용으로 확인했다. 기준 ZIP SHA-256은 감독관 기준 기록을 참조한다.

- `VerificationScope.canonical_bytes()`는 캐시 가능한 매 요청마다 정렬 JSON, UTF-8 인코딩을 다시 만든다. scope 내용이 같아도 호출과 임시 bytes 할당은 반복된다.
- `_key()`는 scope와 전체 proof를 SHA-256으로 처리한다. proof가 크면 매 조회에서 proof 전량을 읽는다. 길이 접두어와 도메인 접두어도 해시 입력에 포함된다.
- `get_or_verify()`는 전역 RLock으로 in-flight 맵을 확인하고 사용자 수를 바꾸며, 키별 Lock으로 hit/miss를 직렬화한다. 캐시 miss에서는 전역 락을 놓고 검증하지만, 동시 동일 키 miss를 하나로 합치는 목적상 flight 관리 비용은 매 요청에 든다.
- hit는 전역 락 안에서 LRU를 갱신하고 immutable 값 검사, HMAC 재계산 및 constant-time 비교를 한다. miss 검증 후에는 entry, integrity payload, HMAC 및 맵/LRU 저장 객체를 만든다. 반환 경로도 result/cache-result 객체를 만든다.
- positive 결과만 저장하고 만료·TTL·proof 크기·entry 수·logical bytes·in-flight 수를 제한한다. `logical_bytes`는 RSS 상한이 아니다. HMAC은 동일 프로세스 안의 우발 변조 탐지이지, 프로세스 침해를 막는 보호가 아니다.
- API에 들어오는 scope가 호출자 제공 값이면 그 호출자가 최신 trust/checkpoint/rules/freshness 상태를 반영해야 한다. 이 후보는 `provider()`를 매 호출마다 다시 불러 현재 scope snapshot을 받도록 했다. provider 자체가 낡은 상태를 반환하면 이를 보완하지는 못한다.

## 구현 및 안전 경계

[`adaptive_memo.py`](adaptive_memo.py)는 세 경로를 제공한다. `Direct`는 매번 Ed25519 검증한다. `EagerReference`는 비교 전용으로 scope 직렬화, 전체 입력 SHA-256, HMAC, RLock/LRU를 재구현했다. 기존 첨단2-1 모듈을 import하거나 복사하지 않았다. `Adaptive`는 3행 Count-Min 빈도 스케치를 probation/admission에만 쓴다.

Adaptive는 매 요청 `provider()`를 호출한다. 승인 hit는 immutable `Scope + message bytes + signature bytes + public-key bytes` 전체가 정확히 일치하고, canonical scope가 같으며, 만료되지 않은 positive entry가 있을 때만 반환한다. 근사 sketch 충돌은 잘못 admission을 앞당길 수 있으나 승인 판정 키가 아니므로 다른 proof를 받아들이지 않는다. 잘못된 서명은 저장하지 않는다. entry 수, 추산 logical bytes, TTL이 제한된다. 결과는 고정 문자열 `valid`만 저장한다.

비용 기반 기준은 측정한 직접 검증 비용 `V`, hit 비용 `H`, eager miss의 검증 제외 오버헤드 `M`으로 계산했다.

`p_break_even = M / ((V - H) + M)` (V > H일 때)

이번 캘리브레이션은 `V=109,601 ns`, `H=8,843 ns`, `M=10,521 ns`, 따라서 손익분기 반복률 `9.455%`였다. 실측 변동을 감안해 5%p 여유를 더한 14.455% 추정 반복률을 넘고 관측 32건이 쌓이기 전에는 캐시를 사용하지 않는다. 그 아래는 매번 직접 검증한다. 스케치 자체 비용은 이 식에 정확히 별도 항목으로 들어가지 않으므로, 낮은 반복률에서 후보가 느리면 채택 기준에서 탈락시킨다.

## workload 정의 및 실행 결과

각 행은 정확히 1,200개 요청이다. “반복률”은 **측정 스트림의 요청 중 이전에 나온 유효 proof와 message/signature/public key가 완전히 같은 요청의 비율**이다. 구성은 0/1200, 120/1200, 300/1200, 600/1200, 900/1200, 1200/1200이다. 100% 경우에만 같은 유효 서명 seed를 측정 시작 전에 준비해 모든 측정 요청이 그 선행 seed를 중복하도록 했다. 나머지는 신규 proof와 중복 참조를 섞고, 각 중복은 이미 등장한 proof만 선택한다. 이벤트 순서는 비율별 고정 시드로 섞었다. 각 메서드는 같은 이벤트 순서를 받으며, 메서드 실행 순서는 반복마다 섞었다. 각 호출에서 새 bytes 객체를 복사 생성했다.

모든 입력은 실제 Ed25519 서명이고 메서드 모두 같은 유효성 조건을 썼다. 이 검증기는 공개키 서명 유효성만 검사하며 체인 증거 구조·공개키 권한/신뢰·체크포인트 정당성을 검증하는 제품 검증기가 아니다. 따라서 `valid`는 이 benchmark의 서명검증 결과일 뿐 실제 체인 수락 판정이 아니다. 1,200개 × 3회, 비율 6개, 메서드 3개를 수행했다. 표의 시간과 `tracemalloc`은 동일 경로에 적용했다. `results.csv`는 전체 반복·카운터, `raw-summary.csv`는 원시 요약을 보존한다.

| 반복 요청 비율 | Direct 중앙값 ms | Eager 중앙값 ms | Adaptive 중앙값 ms | Adaptive 검증 횟수 | Adaptive hit 수 | 판정 |
|---:|---:|---:|---:|---:|---:|---|
| 0% | 152.109 | 242.231 | 218.349 | 1,200 | 0 | adaptive가 direct보다 43% 느림 |
| 10% | 156.763 | 245.186 | 226.794 | 1,200 | 0 | adaptive가 direct보다 45% 느림 |
| 25% | 152.914 | 208.311 | 228.709 | 1,090 | 110 | adaptive가 direct보다 50% 느림 |
| 50% | 146.699 | 156.801 | 172.489 | 810 | 390 | adaptive가 direct보다 18% 느림 |
| 75% | 154.654 | 104.988 | 132.929 | 457 | 743 | direct보다 14% 빠르지만 eager보다 27% 느림 |
| 100% | 161.288 | 65.616 | 80.297 | 32 | 1,168 | direct보다 50% 빠르지만 eager보다 22% 느림 |

한 가지 중요한 실패 원인은 adaptive가 전체 입력 BLAKE2s와 sketch용 추가 해시들을 매번 수행한다는 점이다. 함수 단위 중앙값은 scope JSON 3,395 ns, SHA-256 전체 키 531 ns, adaptive admission hash 3회 해시 포함 2,213 ns, HMAC 1,132 ns, RLock 획득/해제 190 ns, fresh bytes 복사 781 ns, Ed25519 검증 호출 102,269 ns였다. 따라서 검증 자체보다 작은 비율이라도 저반복 경로에서는 누적 Python 처리 비용이 중요했다. Eager miss/hit 비용과 `tracemalloc` 계측을 포함한 실제 전체 시간은 함수 단위 수치의 단순 합과 다를 수 있다.

## 검증 및 제한

[`test_adaptive_memo.py`](test_adaptive_memo.py)는 5개 unittest를 포함한다. exact proof/scope, 매 호출 최신 provider 조회, trust/rules/checkpoint/freshness 변경 시 miss, sketch 충돌이 acceptance를 바꾸지 않는 점, 잘못된 서명, TTL과 proof 만료, entry/bytes 상한, 동시 동일 proof 호출을 확인했다. 이 동시성 시험은 결과 정확성만 검사하며 통계 카운터의 스레드 안전성이나 성능을 주장하지 않는다. 벤치마크와 cost probe는 단일 스레드다.

실행 명령:

ZIP 내부 `첨단2-2/`에서 다음을 실행한다.

```bash
cd worker2
python test_adaptive_memo.py
python benchmark.py
python cost_breakdown.py
```

`cryptography==50.0.0`은 `requirements.txt`에 고정했다. 이 패키지의 공개 라이선스 표현은 Apache-2.0 OR BSD-3-Clause이며, 시험 환경은 별도 wheel을 포함하지 않고 OS/가상환경에 설치된 패키지를 사용했다. 출처: https://github.com/pyca/cryptography

시험 결과: `Ran 5 tests ... OK`; benchmark 종료 코드 0; cost probe 종료 코드 0. pytest는 이 실행 환경에 설치되어 있지 않아 표준 라이브러리 `unittest`로 실행했다. 하드웨어, RSS, 전력, 발열, 통신, Android/NDK, 장애 주입은 미실시다. 성능 결과는 단일 Python 환경·짧은 workload에 한정되며 생산 적용에 필요한 동기화/실측/보안 검토를 대신하지 않는다.

## 제출 및 파일 목록

- `adaptive_memo.py`: 비교 가능한 Direct/EagerReference/Adaptive 구현
- `test_adaptive_memo.py`: 정확성 및 제한 테스트
- `benchmark.py`: workload 생성과 비교 실행
- `cost_breakdown.py`: 함수 비용 probe
- `results.csv`, `raw-summary.csv`, `cost-breakdown.csv`: 실제 실행 자료
- `README.md`: 재실행 요약
- `SHA256SUMS`: 포함 파일 지문

후속 재실험은 ARM64 Android/NDK, 고정된 thermal state, 여러 세션과 cold/warm cache, 더 큰 proof 크기, invalid proof 비율, 높은 동시성에서 수행해야 한다. 현 단계에서 모바일1 코드에 적용하지 않는다.
