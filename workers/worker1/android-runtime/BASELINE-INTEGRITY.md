# 첨단2-3 worker1 checksum manifest correction in this work copy

The read-only 첨단2-3 ZIP and source branch were left unchanged. In the 첨단2-4 working copy, `workers/worker1/SHA256SUMS` was regenerated from the actual worker1 files. The prior manifest had 8 mismatches among 24 entries:

- `REPORT.md`
- `android/CMakeLists.txt`
- `android/native_stride_jni.c`
- `run.sh`
- `run_sanitizers.sh`
- `src/bench.c`
- `src/stride_batch.c`
- `src/stride_batch.h`

The manifest correction changes no source code or test result. `sha256sum -c SHA256SUMS` passes for all 24 entries in this work copy.
