#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/scripts/android-build-common.sh"
WORK_ROOT="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/cheomdan-android-arm64"
BUILD_DIR="$WORK_ROOT/att2-jni-build"
att2_android_toolchain_init
att2_prepare_android_openssl android-arm64 "$WORK_ROOT"
att2_build_android_jni "$ROOT/baseline/첨단2-2/worker1/android" \
  "$BUILD_DIR" arm64-v8a "$ATT2_OPENSSL_PREFIX" "$ATT2_OPENSSL_CRYPTO_LIBRARY" \
  libatt2_batch_jni.so AArch64
