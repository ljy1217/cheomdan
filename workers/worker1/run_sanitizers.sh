#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$ROOT"
OPENSSL_CFLAGS=$(pkg-config --cflags openssl)
OPENSSL_LIBS=$(pkg-config --libs openssl)
CC=${CC:-cc}
"$CC" -O1 -g -std=c11 -Wall -Wextra -Werror -fno-omit-frame-pointer \
  -fsanitize=address,undefined -Isrc $OPENSSL_CFLAGS \
  src/stride_batch.c src/bench.c $OPENSSL_LIBS -o worker1-bench-sanitized
# LeakSanitizer cannot initialize in this ptrace-restricted runner; ASan and UBSan remain enabled.
ASAN_OPTIONS=detect_leaks=0:halt_on_error=1 UBSAN_OPTIONS=halt_on_error=1 \
  ./worker1-bench-sanitized --self-test
