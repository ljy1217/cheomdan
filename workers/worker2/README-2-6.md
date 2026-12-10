# 첨단2-6 결과

이번 실험은 Merkle SHA-256 payload 결합 할당을 대상으로 했다. Streaming hash candidate는 같은 frontier 검증 core와 입력을 썼지만 12개 조건 중 11개에서 느리고 peak-memory 차이는 최대 1.255%여서 폐기했다.

- 전체 비교와 한계: [REPORT-2-6.md](REPORT-2-6.md)
- 기준 구현: `merkle_frontier.py`
- 분리된 폐기 후보: `experiments/rejected_hash_streaming.py`
- 검증: `test_merkle_frontier.py`, `tests-2-6.log`
- 실행 코드와 근거: `benchmark-2-6.py`, `benchmark-2-6-console.txt`, `results-2-6.csv`
- 무결성: `SHA256SUMS-2-6.txt`

모든 측정은 x86_64 컴퓨터에서 진행했다. 모바일1 통합, ARM64/Android, 전력·발열은 시험하지 않았다.
