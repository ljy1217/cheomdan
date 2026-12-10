# 첨단2-4 워커2 검증 기록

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
