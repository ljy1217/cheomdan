#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
WORKER_DIR="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
ANDROID_DIR="$WORKER_DIR/android"
PROJECT_DIR="$WORKER_DIR/android-runtime"
ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-${ANDROID_HOME:?ANDROID_HOME is required}/ndk/27.3.13750724}"
RUNNER_TEMP="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"

test -x "$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
export ANDROID_NDK_ROOT
export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"

# Reuse the reviewed ARM64 build path without changing its source files.
"$ANDROID_DIR/build-android-arm64.sh"
ARM64_LIB="$RUNNER_TEMP/att23-android-arm64/cmake-build/libatt23_stride_jni.so"
test -s "$ARM64_LIB"
mkdir -p "$PROJECT_DIR/app/src/main/jniLibs/arm64-v8a"
cp "$ARM64_LIB" "$PROJECT_DIR/app/src/main/jniLibs/arm64-v8a/libatt23_stride_jni.so"

# The x86_64 ABI is used only by the GitHub Android emulator smoke test.
WORK_ROOT="$RUNNER_TEMP/att24-android-x86_64"
OPENSSL_VERSION="3.5.10"
OPENSSL_SHA256="809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03"
ARCHIVE="$WORK_ROOT/openssl-${OPENSSL_VERSION}.tar.gz"
SOURCE="$WORK_ROOT/openssl-${OPENSSL_VERSION}"
PREFIX="$WORK_ROOT/openssl-install"
BUILD_DIR="$WORK_ROOT/cmake-build"
mkdir -p "$WORK_ROOT"
if [[ ! -s "$ARCHIVE" ]]; then
  curl --fail --location --retry 3 \
    "https://github.com/openssl/openssl/releases/download/openssl-${OPENSSL_VERSION}/openssl-${OPENSSL_VERSION}.tar.gz" \
    --output "$ARCHIVE"
fi
printf '%s  %s\n' "$OPENSSL_SHA256" "$ARCHIVE" | sha256sum --check --status || {
  echo "OpenSSL ${OPENSSL_VERSION} archive checksum mismatch" >&2
  exit 1
}
if [[ ! -x "$SOURCE/Configure" ]]; then
  mkdir -p "$SOURCE"
  tar -xzf "$ARCHIVE" -C "$SOURCE" --strip-components=1
fi
if [[ ! -d "$PREFIX/include/openssl" ]]; then
  cd "$SOURCE"
  ./Configure android-x86_64 -D__ANDROID_API__=26 no-shared no-tests --prefix="$PREFIX"
  make -j2 build_sw
  make install_sw
fi
OPENSSL_CRYPTO_LIBRARY="$(find "$PREFIX" -type f -name libcrypto.a -print -quit)"
test -n "$OPENSSL_CRYPTO_LIBRARY"
cmake -S "$ANDROID_DIR" -B "$BUILD_DIR" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=x86_64 \
  -DANDROID_PLATFORM=26 \
  -DOPENSSL_ROOT_DIR="$PREFIX" \
  -DOPENSSL_INCLUDE_DIR="$PREFIX/include" \
  -DOPENSSL_CRYPTO_LIBRARY="$OPENSSL_CRYPTO_LIBRARY" \
  -DOPENSSL_USE_STATIC_LIBS=TRUE
cmake --build "$BUILD_DIR" --parallel 2
X86_LIBRARY="$BUILD_DIR/libatt23_stride_jni.so"
test -s "$X86_LIBRARY"
ELF_HEADER="$("$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" -h "$X86_LIBRARY")"
printf '%s\n' "$ELF_HEADER" | grep -Eq 'Machine:.*X86-64'
mkdir -p "$PROJECT_DIR/app/src/main/jniLibs/x86_64"
cp "$X86_LIBRARY" "$PROJECT_DIR/app/src/main/jniLibs/x86_64/libatt23_stride_jni.so"

sha256sum \
  "$PROJECT_DIR/app/src/main/jniLibs/arm64-v8a/libatt23_stride_jni.so" \
  "$PROJECT_DIR/app/src/main/jniLibs/x86_64/libatt23_stride_jni.so"
echo "ATT24_NATIVE_ABI_BUILDS_PASS arm64-v8a+x86_64; OpenSSL=${OPENSSL_VERSION}; API=26"
