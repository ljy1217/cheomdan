# 첨단2-6 Android 실행 검증 결과

- 기준 commit: `c2aedcaf550b0693d262d382c7794f2cd8f228fa`
- 실행 코드 변경 commit: `b9c9f6fc6332e63b1ff73244cd8081e7dfe5e36c`
- 브랜치: `worker1/android-real-runtime-2-6`
- Actions run: [#48511986947](https://github.com/ljy1217/cheomdan/actions/runs/48511986947) — failure
- 결과 기록: 2026-12-10 UTC

## 단계별 실제 결과

| 단계 | 결과 |
| --- | --- |
| Android SDK/NDK 패키지 설치 | 성공 |
| arm64-v8a 및 x86_64 JNI 라이브러리 빌드 | 성공 |
| Debug APK 조립 | 실패 |
| APK 전용 artifact 업로드 | 건너뜀 (APK 파일이 생성되지 않음) |
| Emulator 설치·앱 실행 시험 | 건너뜀, 미실시 |
| always-run 진단 artifact | 성공, 200 bytes |

APK 조립 오류 로그 발췌:

```text
Could not GET 'https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.pom'.
Received status code 429 from server: Too Many Requests
BUILD FAILED in 2m 15s
Process completed with exit code 1.
```

이 오류로 APK를 만들지 못했습니다. 따라서 APK SHA-256 및 APK 다운로드 파일은 없습니다. 에뮬레이터 실행 여부나 테스트 결과를 주장하지 않습니다.

## 보존 artifact

- 이름: `att26-android-emulator-evidence`
- Artifact ID: `16387800123`
- 크기: 200 bytes
- Artifact ZIP SHA-256: `8a93cedec193109c76d874c7aae0d7a7aeff98f13da62332795f25780a4f9c1f`
- 다운로드: [Actions artifact](https://github.com/ljy1217/cheomdan/actions/runs/48511986947/artifacts/16387800123)
- 이 artifact는 시험 실행 전 `NOT_STARTED` 상태 기록만 보존하며 APK를 포함하지 않습니다.

이 결과는 첨단2-5에 이미 있던 Android C/JNI 런타임의 실행 경로 검증 시도입니다. JNI 알고리즘 또는 앱 시험 코드는 수정하지 않았습니다. 이번 run은 유일한 실행이며 재실행하지 않았습니다.
