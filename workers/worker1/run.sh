#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$ROOT"
OPENSSL_CFLAGS=$(pkg-config --cflags openssl)
OPENSSL_LIBS=$(pkg-config --libs openssl)
CC=${CC:-cc}
"$CC" -O3 -std=c11 -Wall -Wextra -Werror -Isrc $OPENSSL_CFLAGS \
  src/stride_batch.c src/bench.c $OPENSSL_LIBS -o worker1-bench
./worker1-bench --self-test
mkdir -p results
./worker1-bench > results/raw_trials.csv
