#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$ROOT"
REPO_ROOT=${REPO_ROOT:-$(CDPATH= cd -- "$ROOT/../.." && pwd)}
BASELINE_SRC="$REPO_ROOT/baseline/첨단2-2/worker1/src/batch_core.c"
BASELINE_INCLUDE="$REPO_ROOT/baseline/첨단2-2/worker1/src"
test -f "$BASELINE_SRC" || { echo "baseline source missing: $BASELINE_SRC (set REPO_ROOT)" >&2; exit 2; }
OPENSSL_CFLAGS=$(pkg-config --cflags openssl)
OPENSSL_LIBS=$(pkg-config --libs openssl)
CC=${CC:-cc}
"$CC" -O3 -std=c11 -Wall -Wextra -Werror -Isrc -I"$BASELINE_INCLUDE" $OPENSSL_CFLAGS \
  src/stride_batch.c src/bench.c "$BASELINE_SRC" $OPENSSL_LIBS -o worker1-bench
./worker1-bench --self-test
mkdir -p results
./worker1-bench > results/raw_trials.csv
