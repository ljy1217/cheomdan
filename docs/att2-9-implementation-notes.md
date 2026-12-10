# 첨단2-9 구현 및 검증 기록

## 기준

- 기준 통합 브랜치: `cleanup/att2-2-7-structure`
- 기준 커밋: `38c3ff5c091ce6cd4c11fed1d5f7db7d2cffd0f5`
- 기준 ZIP: `첨단2-8-원본.zip`
- 기준 ZIP SHA-256: `0e83afb7b44f4b7e1078d74d8dd140ba0de3d14bdb68c409576f21addb09262b`
- 작업 브랜치: `worker1/att2-9-jni-merkle-resource-caps`

## 변경 사항

### JNI

- `digestOne`은 배열 길이를 읽은 뒤 `GetByteArrayElements`를 호출하기 전에 16 MiB 상한을 적용한다.
- 고정 폭 batch는 기존 입력 상한 16 MiB를 유지하고 출력 배열에도 16 MiB 상한을 적용한다.
- 크기 곱셈, 입력 한도, 출력 한도를 공통 C preflight에서 확인한다. JNI 출력 배열은 모든 상한 검사가 끝난 뒤에만 생성한다.
- 기존 16 MiB 입력 한도에서 정상 SHA-256 출력 일치 조건은 유지한다.

### Merkle

- 첨단2-8의 실행 경로에는 tree size, 높이, batch item, leaf 크기·합계, frontier node 수 상한이 이미 있었다. 이를 다시 구현하지 않았다.
- 그 구조적 상한으로부터 individual proof 1 MiB + 512 bytes, batch path proof 18 MiB, frontier payload 18 MiB, 보수적 최대 69,632 SHA-256 호출이라는 논리 payload·연산 상한을 명시하고 시험에서 확인한다.
- proof 객체는 호출 전에 만들어지는 Python API이므로, 본 모듈은 호출자가 객체를 생성하며 사용한 메모리를 소급 제한하지 않는다. 해당 한계는 raw proof decoder가 추가될 때 별도 처리해야 한다.

## 로컬 시험

- JNI 공통 크기 preflight C 시험: 통과. 입력 상한 포함값, 출력 상한 포함값, 각각 1 초과, 곱셈 오버플로 유도값을 확인했다.
- C 주소·미정의 동작 sanitizer 자체 시험: 통과.
- Merkle unittest: 12개 통과.
- Merkle 비교 벤치마크: 120행, 동일 proof 및 설정으로 기존 uncapped reference와 resource-capped verifier를 비교했다. hash call 수는 쌍마다 같았다. resource-capped 쪽의 중앙 처리시간 오버헤드는 size-pattern 조합 12개의 중앙값 기준 7.6%였고 `tracemalloc` peak는 32 bytes 높았다. 표본이 5회이고 호스트 시험이므로 휴대폰 성능으로 해석하지 않는다.
- 첨단2-9 GitHub Actions에서 Android SDK/NDK 빌드, arm64-v8a 및 x86_64 JNI 라이브러리 빌드, debug APK 조립, APK artifact 보존 및 SHA-256 확인이 통과했다. Workflow run: `48546123794`.
- Worker 2 CI: 통과. Workflow run: `48546124141`.
- Native/Android ABI CI: 통과. Workflow run: `48545725107` (동일 코드 소스 커밋 `a02d05455f992593a87b94b4c1e499b6b4ef3a6a`; 이후 커밋은 CI 설정과 문서만 변경).
- Android guard 시험은 APK에 포함됐으나 실행은 건너뛰어 미실시다. 에뮬레이터 단계는 첨단2-8에서 확인한 KVM 환경 문제를 반복하지 않도록 비활성화했다. 실제 휴대폰 실행·발열·배터리 시험도 미실시다.

## Android 검증 상태

새 Android guard 시험은 단건 16 MiB + 1 byte 및 batch output 16 MiB + 1 byte 거부를 검사하도록 추가했다. APK는 CI에서 조립·보존됐지만 Android guard 시험 자체는 아직 실행되지 않았다. 코드·APK의 최종 커밋 일치 여부와 APK SHA-256은 첨부 제출 manifest에 기록한다. 실제 휴대폰 시험은 미실시다.
