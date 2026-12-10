#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
WORKER_DIR="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
REPO_ROOT="$(cd "$WORKER_DIR/../.." && pwd)"
ANDROID_DIR="$WORKER_DIR/android"
PROJECT_DIR="$WORKER_DIR/android-runtime"
RUNNER_TEMP="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
source "$REPO_ROOT/scripts/android-build-common.sh"
att2_android_toolchain_init

for ABI_PAIR in "arm64-v8a android-arm64 AArch64" "x86_64 android-x86_64 X86-64"; do
  read -r ABI TARGET MACHINE <<< "$ABI_PAIR"
  WORK_ROOT="$RUNNER_TEMP/cheomdan-android-$ABI"
  att2_prepare_android_openssl "$TARGET" "$WORK_ROOT"
  BUILD_DIR="$WORK_ROOT/cmake-build"
  att2_build_android_jni "$ANDROID_DIR" "$BUILD_DIR" "$ABI" \
    "$ATT2_OPENSSL_PREFIX" "$ATT2_OPENSSL_CRYPTO_LIBRARY" \
    libatt23_stride_jni.so "$MACHINE"
  LIBRARY="$BUILD_DIR/libatt23_stride_jni.so"
  ABI_DIR="$PROJECT_DIR/app/src/main/jniLibs/$ABI"
  mkdir -p "$ABI_DIR"
  cp "$LIBRARY" "$ABI_DIR/libatt23_stride_jni.so"
done

sha256sum \
  "$PROJECT_DIR/app/src/main/jniLibs/arm64-v8a/libatt23_stride_jni.so" \
  "$PROJECT_DIR/app/src/main/jniLibs/x86_64/libatt23_stride_jni.so"
echo "ATT211_NATIVE_ABI_BUILDS_PASS arm64-v8a+x86_64; OpenSSL=${ATT2_OPENSSL_VERSION}; API=${ATT2_ANDROID_API}"
