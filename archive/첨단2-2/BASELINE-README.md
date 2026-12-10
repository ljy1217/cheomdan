# 첨단2-2 — 독립 첨단 기술 실험판

## 판정 요약

이 판에는 ARM64/Android 휴대폰에서 우수성이 확인된 채택 기술이 없다. x86_64 컴퓨터에서 새 C 배치 처리 코어와 적응형 Ed25519 서명 메모이제이션 후보를 실제 구현하고 재실행했다. C 코어의 호출·context 수는 감소했으나 시간 개선은 입력 크기별로 엇갈렸고 JNI/휴대폰 효과를 측정하지 못했다. 적응형 후보는 반복률이 낮은 구간에서 직접 검증보다 느리고 모든 비율에서 eager 비교 경로보다 느려 운영 후보에서 제외한다. 캐시 실험의 `valid`는 서명 유효성만 뜻하며 전체 체인 증거·신뢰 검증이 아니다.

두 작업은 호스트에서 실제 실행되었다. 실제 Android NDK 빌드, ARM64 코드 실행, 휴대폰 배터리·발열·네트워크·저장장치 시험은 **미실시**다. 세부 독립 재시험과 보류 이유는 `supervisor/감독관-독립검증-판정.md`에 있다.

## 작업 구분

- `worker1/`: 레코드별 C 호출과 pointer/flat batch C 경로의 SHA-256 출력 정확성·처리시간·context 수 비교. Android JNI/CMake는 미빌드 스캐폴드다.
- `worker2/`: direct, eager cache, adaptive probation 후보를 0/10/25/50/75/100% 중복률에서 비교. 안전성 시험과 원시 시간·비용 자료 포함.
- `supervisor/`: 지시서, 입력 기준판 해시, 환경 확인, 독립 재시험, 승인/미실시 판정.

## 재실행

- `worker1/`에서 `sh ./run_host.sh` (GCC, OpenSSL 개발 헤더 및 pkg-config 필요).
- `worker2/`에서 `python test_adaptive_memo.py`, `python benchmark.py`, `python cost_breakdown.py` (`requirements.txt` 의존).
- 재실행하면 해당 worker의 원시 결과 CSV를 갱신한다. 휴대폰 성능 판정에는 Android/ARM64 기기에서 별도 교차 시험이 필요하다.

## 기준과 파일 관리

- 기준 입력: `첨단2-1.zip`, SHA-256 `4a60ca76ba07cd22a2ff2c1429058cc042352a5140cb1882b4e8fa949940f4db`.
- 원본 ZIP과 기존 모바일1 프로젝트는 이 산출물에 중첩하거나 수정하지 않았다.
- 내부 최상위 디렉터리는 `첨단2-2/`다. 다음 판 파일명은 `첨단2-3.zip`으로 순차 관리한다.
- `SHA256SUMS.txt`는 이 판에 포함된 각 일반 파일의 SHA-256을 기록하며 manifest 자체는 제외한다.
