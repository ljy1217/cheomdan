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

At that stage, `sha256sum -c SHA256SUMS` passed for the 24 original entries. The 첨단2-5 work copy adds Android runtime reliability files; its regenerated worker1 manifest contains 37 entries and is verified before commit.
