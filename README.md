# 첨단2 — 독립 모바일 기술 실험실

전용 공개 저장소: `ljy1217/cheomdan` (검증된 GitHub repository ID `1490726044`).

## 운영 구조

- `main`은 감독관이 읽고 실행한 기준판과 자동 시험만 둔다.
- `worker1/**`는 ARM64/Linux 및 Android NDK 묶음 SHA-256 재평가 브랜치다.
- `worker2/**`는 종료된 반복 증거 캐시 연구와 겹치지 않는 새 알고리즘 브랜치다.
- `archive/첨단2-2/worker2/`는 첨단2-2의 종료된 캐시 실험을 보존한 기록이다. 새 개발이나 CI의 운영 후보로 쓰지 않는다.
- GitHub Actions 로그에 실제 컴파일/실행 결과를 남긴다. Linux ARM64 실행, Android NDK 교차 빌드, 실제 Android 기기 실행은 각각 다른 시험으로 표기한다.

## 현재 기준

The 첨단2-10 baseline candidate is `worker1/att2-10-memory-bounded-jni-merkle` at `91e36a3bf7522d6ef8fe7e76e7f752614aa8024c`. The 첨단2-11 code-organization review starts from that source commit on `cleanup/att2-11-code-organization`; it does not modify `main` or a worker branch. It retains the bounded Merkle wire parser and JNI direct-output path while separating wire framing from shared verifier data, aligning the wire benchmark's verifier, isolating a rejected experiment from CI, and correcting Android harness naming. See `docs/att2-11-structure-audit.md` for the inventory and change rationale. The Android APK remains a debug benchmark artifact; no physical-device performance is claimed.

`baseline/첨단2-2/worker1/`은 첨단2-2에서 C SHA-256 core를 고정 벡터·빈 입력·경계 조건 및 결과 일치 시험으로 통과시킨 소스다. 이전 호스트 timing은 ARM64/Android 성능 승인으로 간주하지 않는다. 첨단2-2 ZIP SHA-256은 `5ed7b5f5c4de5a59cd298efd5c081d4caa456527c27e4ca9fb4102b27db85f0e`다.

`archive/첨단2-2/worker2/`는 보존 전용이다. 새 worker2는 캐시 코드를 복사/가져오거나 같은 문제를 이름만 바꿔 다시 구현하지 않는다.

## 재현

호스트 C 시험은 `baseline/첨단2-2/worker1/`에서 `sh ./run_host.sh`로 실행한다. ARM64 native 시험과 NDK 빌드는 `.github/workflows/`에서 자동 실행된다. NDK job은 ARM64 Android ABI 바이너리를 교차 컴파일하고 ELF 기계 형식을 검사한다. Android 기기 실행/배터리/발열 시험은 포함하지 않는다.

## 통합 정리 작업 브랜치

`cleanup/att2-2-7-structure`는 과거 2-7 정리 브랜치다. 현재 2-11 구조 정리는 `cleanup/att2-11-code-organization`에서 첨단2-10 커밋을 기준으로 진행한다. `main`과 워커 원격 브랜치는 수정·병합하지 않는다. 이 저장소는 연구·벤치마크용이며 debug APK 생성만으로 Android runtime, 실기기, 배터리 시험 또는 운영 제품을 승인하지 않는다.

Android 실험 앱은 화면·시험 조정·정확성 검사·통계·기기 계측·파일 저장 책임을 별도 Java 클래스로 둔다. 세 Android 빌드 스크립트는 `scripts/android-build-common.sh`의 고정 OpenSSL/NDK 준비 절차를 공유하며, 기준/후보 CMake 소스와 ABI 산출물은 분리한다. 워커2의 `merkle_frontier.py`는 기존 import 호환 façade이고, 공통 검사와 알고리즘별 실행은 별도 모듈에 있다. 구조와 시험 상태는 `docs/att2-2-7-cleanup.md`에서 기록한다.

## 보안 및 라이선스

공개 저장소에는 비밀키·토큰·계정 인증정보를 커밋하지 않는다. 현재 저장소에 프로젝트 자체의 `LICENSE`가 없으므로 공개 열람이 제3자 재사용 권한을 의미하지 않는다. 사용한 시스템 OpenSSL은 별도 런타임/빌드 의존성이며, worker2 연구 기록의 Python `cryptography` 의존성은 archive에 버전과 license expression을 기록했다. OpenSSL Android build workflow는 upstream source의 고정 SHA-256을 확인하고 임시 runner에서만 빌드한다. 외부 의존성 소스/바이너리는 저장소에 vendor하지 않는다.

## 비용

이 저장소는 public이다. Actions는 GitHub-hosted standard `ubuntu-24.04` x64 및 `ubuntu-24.04-arm` runner만 사용한다. GitHub 문서 기준 public 저장소에서 standard hosted runner는 무료/무제한이다. 별도 VM, self-hosted runner, 유료 artifact service는 설정하지 않았다. GitHub public Actions 및 OpenSSL/NDK 이미지 가용성은 바뀔 수 있으므로 실제 run의 결과를 기준으로 기록한다.
