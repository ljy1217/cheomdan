# 첨단2-2 기준판 판정 기록

기준 ZIP: `첨단2-2.zip`  
SHA-256: `5ed7b5f5c4de5a59cd298efd5c081d4caa456527c27e4ca9fb4102b27db85f0e`  
무결성: ZIP test 통과, 내부 root `첨단2-2/`, 중첩 ZIP 없음.

## 채택 상태

- C SHA-256 batch core: x86_64 host compile/self-test 및 240개 timing 행을 감독관이 별도 사본에서 재실행했다. 고정 결과·빈 입력·1/4/16/64개 batch 간 결과 동등성·잘못된 범위 거부가 통과했다. 재실행과 worker 측정에서 입력 크기별 timing 우위가 일관되지 않았다. 아직 ARM64 native 실행과 Android NDK/기기 시험이 필요하며 최적화 기술로는 승인되지 않았다.
- 첨단2-2 worker2 repeated proof adaptive cache: 시험 5/5와 혼합 반복률 benchmark를 재실행했다. 새 적응형 방식은 낮은 반복률에서 direct보다 느리고 모든 구간에서 eager baseline보다 느렸다. 본 연구를 종료했고 새 worker2 개발은 다른 알고리즘을 선택한다.
- Android JNI scaffold: source-level inspection only; Android toolchain에서 build되지 않았다. Android NDK에는 private system `libcrypto.so`를 안정 의존성으로 쓰지 않는다. CI는 pinned OpenSSL static source build를 사용한다.

## 경계

x86_64 host timing은 ARM64, Android, 실제 phone, 배터리 또는 thermal 결과가 아니다. Linux ARM64 runner에서 성공해도 Android ABI build/run이나 실제 phone 측정이 성공했다는 뜻이 아니다. Workflow logs에는 runner architecture, compiler/toolchain, full output-equality counts, raw CSV 또는 artifact 경로를 따로 기록한다.

외부 기술 출처 및 라이선스 확인:

- OpenSSL official downloads (3.5.10, Apache-2.0 since 3.0): https://openssl-library.org/source/
- OpenSSL official Android cross-build notes: https://github.com/openssl/openssl/blob/openssl-3.5.10/NOTES-ANDROID.md
- Android NDK stable native APIs (private system libraries such as platform `libcrypto` are not a stable NDK API): https://developer.android.com/ndk/guides/stable_apis
- GitHub Actions standard runner availability/pricing: https://docs.github.com/en/actions/reference/runners/github-hosted-runners
- GitHub runner image software inventory: https://github.com/actions/runner-images
