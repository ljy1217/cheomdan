#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$ROOT"
OPENSSL_CFLAGS=$(pkg-config --cflags openssl)
OPENSSL_LIBS=$(pkg-config --libs openssl)
cc -O3 -std=c11 -Wall -Wextra -Werror -fPIC -fvisibility=hidden \
  -Isrc $OPENSSL_CFLAGS -shared src/batch_core.c $OPENSSL_LIBS \
  -o libbatchcore.so
cc -O3 -std=c11 -Wall -Wextra -Werror -Isrc src/host_bench.c \
  -L. -lbatchcore -Wl,-rpath,'$ORIGIN' -o host_bench
./host_bench --self-test
./host_bench > results/raw_trials.csv
printf 'wrote %s/results/raw_trials.csv\n' "$ROOT"
