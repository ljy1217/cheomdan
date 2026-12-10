#!/usr/bin/env bash
set -euo pipefail

ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-${ANDROID_HOME:-/usr/local/lib/android/sdk}/ndk/27.3.13750724}}"
WORK_ROOT="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/att23-android-arm64"
OPENSSL_VERSION="3.5.10"
OPENSSL_SHA256="809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03"
OPENSSL_ARCHIVE="$WORK_ROOT/openssl-${OPENSSL_VERSION}.tar.gz"
OPENSSL_SOURCE="$WORK_ROOT/openssl-${OPENSSL_VERSION}"
OPENSSL_PREFIX="$WORK_ROOT/openssl-install"
BUILD_DIR="$WORK_ROOT/cmake-build"
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

test -x "$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
export ANDROID_NDK_ROOT
export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
mkdir -p "$WORK_ROOT"

if [[ ! -s "$OPENSSL_ARCHIVE" ]]; then
  curl --fail --location --retry 3 \
    "https://github.com/openssl/openssl/releases/download/openssl-${OPENSSL_VERSION}/openssl-${OPENSSL_VERSION}.tar.gz" \
    --output "$OPENSSL_ARCHIVE"
fi
printf '%s  %s\n' "$OPENSSL_SHA256" "$OPENSSL_ARCHIVE" | sha256sum --check --status || {
  echo "OpenSSL ${OPENSSL_VERSION} archive checksum mismatch" >&2
  exit 1
}
if [[ ! -x "$OPENSSL_SOURCE/Configure" ]]; then
  tar -xzf "$OPENSSL_ARCHIVE" -C "$WORK_ROOT"
fi

if [[ ! -d "$OPENSSL_PREFIX/include/openssl" ]]; then
  cd "$OPENSSL_SOURCE"
  ./Configure android-arm64 -D__ANDROID_API__=26 no-shared no-tests \
    --prefix="$OPENSSL_PREFIX"
  make -j"$(nproc)" build_sw
  make install_sw
fi
OPENSSL_CRYPTO_LIBRARY="$(find "$OPENSSL_PREFIX" -type f -name libcrypto.a -print -quit)"
test -n "$OPENSSL_CRYPTO_LIBRARY"

cmake -S "$SCRIPT_DIR" -B "$BUILD_DIR" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=26 \
  -DOPENSSL_ROOT_DIR="$OPENSSL_PREFIX" \
  -DOPENSSL_INCLUDE_DIR="$OPENSSL_PREFIX/include" \
  -DOPENSSL_CRYPTO_LIBRARY="$OPENSSL_CRYPTO_LIBRARY" \
  -DOPENSSL_USE_STATIC_LIBS=TRUE
cmake --build "$BUILD_DIR" --parallel 2

LIBRARY="$BUILD_DIR/libatt23_stride_jni.so"
test -s "$LIBRARY"
ELF_HEADER="$("$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" -h "$LIBRARY")"
printf '%s\n' "$ELF_HEADER"
printf '%s\n' "$ELF_HEADER" | grep -Eq 'Machine:.*AArch64'
echo "ANDROID_NDK_CROSS_COMPILE_PASS abi=arm64-v8a api=26 openssl=$OPENSSL_VERSION"
echo "ARTIFACT=$LIBRARY"
echo "LIMITATION=ABI-build-and-ELF-inspection-only; no Android device execution"
