#!/usr/bin/env bash
# Shared pinned Android/OpenSSL build steps for baseline and worker1 JNI targets.

ATT2_OPENSSL_VERSION="3.5.10"
ATT2_OPENSSL_SHA256="809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03"
ATT2_ANDROID_API="26"
ATT2_NDK_VERSION="27.3.13750724"
ATT2_OPENSSL_URL="https://github.com/openssl/openssl/releases/download/openssl-${ATT2_OPENSSL_VERSION}/openssl-${ATT2_OPENSSL_VERSION}.tar.gz"

att2_android_toolchain_init() {
  ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-${ANDROID_HOME:-/usr/local/lib/android/sdk}/ndk/${ATT2_NDK_VERSION}}}"
  export ANDROID_NDK_ROOT
  local clang="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
  test -x "$clang" || { echo "Android NDK clang not found: $clang" >&2; return 2; }
  export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
}

att2_prepare_android_openssl() {
  local target="$1" work_root="$2"
  local archive="$work_root/openssl-${ATT2_OPENSSL_VERSION}.tar.gz"
  local source="$work_root/openssl-${ATT2_OPENSSL_VERSION}-${target}"
  local prefix="$work_root/openssl-${target}-install"
  mkdir -p "$work_root"
  if [[ ! -s "$archive" ]]; then
    curl --fail --location --retry 3 "$ATT2_OPENSSL_URL" --output "$archive"
  fi
  printf '%s  %s\n' "$ATT2_OPENSSL_SHA256" "$archive" | sha256sum --check --status || {
    echo "OpenSSL ${ATT2_OPENSSL_VERSION} archive checksum mismatch" >&2
    return 1
  }
  if [[ ! -x "$source/Configure" ]]; then
    mkdir -p "$source"
    tar -xzf "$archive" -C "$source" --strip-components=1
  fi
  if [[ ! -s "$prefix/lib/libcrypto.a" ]]; then
    (
      cd "$source"
      ./Configure "$target" -D__ANDROID_API__="$ATT2_ANDROID_API" no-shared no-tests --prefix="$prefix"
      make -j"${ATT2_BUILD_JOBS:-2}" build_sw
      make install_sw
    ) >&2
  fi
  ATT2_OPENSSL_CRYPTO_LIBRARY="$(find "$prefix" -type f -name libcrypto.a -print -quit)"
  test -n "$ATT2_OPENSSL_CRYPTO_LIBRARY" || {
    echo "OpenSSL libcrypto.a missing for target $target" >&2
    return 1
  }
  ATT2_OPENSSL_PREFIX="$prefix"
}

att2_build_android_jni() {
  local source_dir="$1" build_dir="$2" abi="$3" openssl_prefix="$4"
  local openssl_library="$5" library_name="$6" expected_machine="$7"
  cmake -S "$source_dir" -B "$build_dir" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM="$ATT2_ANDROID_API" \
    -DOPENSSL_ROOT_DIR="$openssl_prefix" \
    -DOPENSSL_INCLUDE_DIR="$openssl_prefix/include" \
    -DOPENSSL_CRYPTO_LIBRARY="$openssl_library" \
    -DOPENSSL_USE_STATIC_LIBS=TRUE
  cmake --build "$build_dir" --parallel 2
  local library="$build_dir/$library_name"
  test -s "$library" || { echo "JNI library missing: $library" >&2; return 1; }
  local readelf="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
  local header
  header="$("$readelf" -h "$library")"
  printf '%s\n' "$header"
  printf '%s\n' "$header" | grep -Eq "Machine:.*${expected_machine}" || {
    echo "Unexpected ELF machine for $abi: expected $expected_machine" >&2
    return 1
  }
  printf 'ANDROID_NDK_CROSS_COMPILE_PASS abi=%s api=%s openssl=%s\n' \
    "$abi" "$ATT2_ANDROID_API" "$ATT2_OPENSSL_VERSION"
  printf 'ARTIFACT=%s\n' "$library"
  printf 'LIMITATION=ABI-build-and-ELF-inspection-only; no Android device execution\n'
}
