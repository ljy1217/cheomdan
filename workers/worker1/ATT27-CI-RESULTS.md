# 첨단2-7 워커1 — 실제 Android 실행 결과

## 기준과 코드

- 첨단2-6 workspace ZIP SHA-256: `d400edab53dc982f72ccbf43a182a1a165a9ebca82ca7120eddcc2b0926281af`
- 지정 저장소: `ljy1217/cheomdan`, repository ID `1490726044`
- 개발 브랜치: `worker1/android-runtime-safety-2-7`
- 구현 commit: `47b4b46049cd7af1e38cad9f6f90307c939f9fcf`
- AVD 경로 보정 commit: `41fa5a89925874b1d3a3ab768c9de614e9db84a7`
- 본 결과 문서는 자동 시험 path filter 밖에 저장하여 workflow를 다시 실행하지 않음.

## Maven 해석 및 빌드

Google Cloud Buildpacks 문서가 Gradle 저장소 예제로 기재한 `https://maven-central.storage-download.googleapis.com/maven2/`를 plugin/dependency repository에서 Maven Central보다 앞에 추가했고, Maven Central은 fallback으로 유지했다. AGP `8.8.2`, Gradle `8.10.2`, Android platform/build tools, NDK, CMake 버전은 고정돼 있다. Workflow build가 성공했고 `com.google.code.findbugs:jsr305:3.0.2` POM/JAR이 resolve됐다. Gradle 기본 로그는 mirror와 fallback 중 실제 선택된 host를 출력하지 않아, 직접 다운로드 출처는 artifact cache만으로 구분할 수 없다.

CI가 캐시된 좌표의 파일 SHA-256을 기록했다.

- `jsr305-3.0.2.jar`: `766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7`
- `jsr305-3.0.2.pom`: `19889dbdf1b254b2601a5ee645b8147a974644882297684c798afe5d63d78dfe`

두 Android ABI의 JNI library build, APK assemble, APK artifact upload가 성공했다. APK는 12,641,444 bytes, SHA-256 `1a7665acfa321ffccaa2ee1585e4411d3dfc5c4c3c504eb9812321e4490e3fb3`이다. APK ZIP artifact ID `16392735694`는 emulator 단계 전에 내려받아 별도 보관했고 SHA256SUMS와 대조했다. [APK artifact 다운로드](https://github.com/ljy1217/cheomdan/actions/runs/48520849946/artifacts/16392735694)

## 실행 시험

- Native/Android ABI workflow run [#48520850095](https://github.com/ljy1217/cheomdan/actions/runs/48520850095): 성공. x86_64/arm64-linux native checks와 arm64-v8a JNI cross-compile이 성공했다.
- 최초 Android runtime run [#48520849946](https://github.com/ljy1217/cheomdan/actions/runs/48520849946): APK 보존 후 emulator가 AVD를 찾지 못했다. 다운로드한 evidence에서 `avd-create.exit=0`, stdout은 x86_64 ABI 자동 선택, stderr에는 SDK XML version 4 parser warning이 남아 있었다. Emulator 로그는 `att27_x86_64.ini` 부재를 나타냈고, ADB wait가 90초 제한으로 종료됐다.
- 보정 run [#48522608665](https://github.com/ljy1217/cheomdan/actions/runs/48522608665): AVD 경로를 `ANDROID_SDK_HOME` / `ANDROID_AVD_HOME`에 일치시키고 `--path`를 지정한 뒤 AVD를 찾았지만, GitHub runner가 KVM을 쓸 권한이 없어 emulator가 시작되지 않았다. 로그: `x86_64 emulation currently requires hardware acceleration`, `/dev/kvm` permission denied. ADB wait가 90초 제한으로 종료됐다.
- 두 실행 모두 APK 설치/activity 시작 전 실패했다. 따라서 Android 앱/JNI 실행, 정확성 경계 검증, Android 속도 및 sampled PSS 측정은 **미실시**다. CI의 JNI compile은 runtime execution으로 계산하지 않는다. 추가 실행은 하지 않았다.

## 실행된 로컬 C 시험

개발 컴퓨터(OpenSSL 3.5.10)에서 기존 C self-test와 ASan/UBSan self-test가 통과했다. 별도 cap 시험은 16 MiB exact input을 baseline SHA-256과 byte 단위 비교해 통과했고, 16 MiB+1 및 size_t 곱셈 overflow 입력을 거부했다. 이는 host C 시험이며 Android 결과가 아니다.

## 보존 파일

- APK artifact: ID `16392735694`, artifact ZIP SHA-256 `fc1302346ce29867e0ebbd4093e3c1d0e8e36b5b52b8cdbb22a59746225ec76c`.
- 최초 emulator evidence: ID `16393345557`, ZIP SHA-256 `0f92c4917e682608c53bfa67d32fc34675e75db696b2c31620e3ef6d7c0ec837`.
- 보정 emulator evidence: ID `16392692797`, ZIP SHA-256 `d87e375caf32ca605fde9632aa4d1b990fb945fb8f6681bd4f8fbb04349e9dd0`.

APK 파일은 CI 원본 artifact와 동일한 SHA-256으로 로컬 workspace에도 보관한다. 실제 Android performance 결과가 없으므로 속도·메모리 우위는 주장하지 않는다.
