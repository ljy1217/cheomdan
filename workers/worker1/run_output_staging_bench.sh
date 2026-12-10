#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$ROOT"
cc -O3 -std=c11 -Wall -Wextra -Werror src/output_staging_bench.c -o output-staging-bench
mkdir -p results
./output-staging-bench > results/output_staging_host.csv
