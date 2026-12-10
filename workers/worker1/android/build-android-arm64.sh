#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../../.." && pwd)"
source "$REPO_ROOT/scripts/android-build-common.sh"
WORK_ROOT="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/att23-android-arm64"
BUILD_DIR="$WORK_ROOT/cmake-build"
att2_android_toolchain_init
att2_prepare_android_openssl android-arm64 "$WORK_ROOT"
att2_build_android_jni "$SCRIPT_DIR" "$BUILD_DIR" arm64-v8a \
  "$ATT2_OPENSSL_PREFIX" "$ATT2_OPENSSL_CRYPTO_LIBRARY" libatt23_stride_jni.so AArch64
