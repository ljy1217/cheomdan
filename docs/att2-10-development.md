# 첨단2-10 개발·시험 기록

## 기준과 범위

- 기준 ZIP: `첨단2-9-원본.zip`
- 기준 ZIP SHA-256: `5694fe8683df4f6f5136556e31326ad9051d56434c5b42f3f12559bfa7fd444a`
- 기준 브랜치: `worker1/att2-9-jni-merkle-resource-caps`
- 기준 커밋: `ec442d687892bb9bcab7761460199c81c5d978aa`
- 작업 브랜치: `worker1/att2-10-memory-bounded-jni-merkle`
- 첨단2-8 정리/통합, JNI/Merkle 자원 상한 재구현: 없음

## 구현

### JNI

- JNI batch output is a caller-owned reusable direct buffer. Native code writes digests into it without allocating a native output staging buffer or returning a Java byte array.
- Java and JNI both validate nonnegative count, positive stride, multiplication, the existing 16 MiB input/output caps, and buffer capacities before hashing.
- Read-only output and overlapping direct input/output address ranges are rejected before hashing.
- The existing per-record `digestOne(byte[])` path is retained as the comparison baseline. Its ART input-copy behavior is VM dependent; large-array critical pinning was not introduced.
- Expected explicit peak buffers in the batch API are the caller's input and output direct buffers. EVP context allocation remains per batch; no new per-record output allocation is added. Physical Android memory/PSS was not measured.

### Merkle

- Added canonical A2MF v1 byte-input API `verify_frontier_bytes`. It validates immutable input, total encoded byte cap, header/version/reserved bytes, tree and leaf counts, per-leaf and total leaf bytes, frontier count, and exact framing before verification.
- Leaves are read-only memoryviews into the original immutable input; the parser does not copy leaf payload bytes. The existing tree, leaf, batch, and frontier caps remain authoritative.
- Hash-call counts and hash input bytes match the copying reference. Verification still checks exact expected indices, duplicate/missing/superfluous nodes, root equality, and all existing structural rules.
- Maximum encoded size is derived from existing caps: `16 MiB + 8*4,096 + 38*65,536 + 20 = 19,300,372 bytes` (18.41 MiB). This is framing overhead accounting, not a change to accepted leaves/nodes.

## Host comparison

`workers/worker2/benchmark-2-10.py` compares the new bounded wire-view path against a bounded reference parser that copies each leaf, with the same root, leaves, tree, indices, limits, and hash work. Five repetitions per case; `tracemalloc` peak measures verifier/parser allocations, excluding the already-present encoded input. It also compares the current dictionary verifier with the existing compact verifier.

| Leaves × bytes each | Wire bytes | Copy parser median / peak | Zero-copy median / peak | Hash calls |
|---|---:|---:|---:|---:|
| 64 × 64 | 4,628 | 152,025 ns / 15,458 B | 153,026 ns / 25,330 B | 127 each |
| 1,024 × 256 | 270,356 | 2,716,616 ns / 552,886 B | 2,521,948 ns / 419,498 B | 2,047 each |
| 4,096 × 4,096 | 16,810,004 | 28,204,293 ns / 18,317,686 B | 22,492,282 ns / 1,837,922 B | 8,191 each |

Raw measurements: `workers/worker2/results-2-10/merkle-wire-benchmark.csv`. In the 4,096 × 4 KiB case the last local run measured 28.20 ms / 18,317,686 bytes for the copy parser and 22.49 ms / 1,837,922 bytes for zero-copy views (about 20.2% less elapsed time and 90.0% lower traced peak). This is a host Python measurement, not a phone estimate. Small-input peak can be higher for views because bounded tuple/view metadata exceeds the tiny payload-copy cost; no improvement is claimed there.

The 첨단2-9 7.6% host overhead measurement showed identical SHA-256 call counts between uncapped reference and capped verifier, so the extra time comes from required input/shape/uniqueness/boundary checks rather than additional hashing. The alternate compact verifier reduced traced allocations in some object-only cases but was slower in others, so the new parser keeps the existing capped dictionary verifier for validation. Required security checks were not removed. The current wire-view path improves the large serialized-input workload against a bounded copying parser, while the 7.6% figure is not claimed eliminated.

## Validation status

- 첨단2-9 ZIP integrity manifest and SHA-256: verified before changes.
- Host C fixed-stride self-test: passed.
- Host C AddressSanitizer/UndefinedBehaviorSanitizer self-test: passed (`detect_leaks=0` as in existing runner).
- Merkle unit tests: 14/14 passed, including immutable zero-copy leaf views, truncation, trailing bytes, wrong version/magic, excessive counts, valid root, malformed proof rejection, and existing cap regressions.
- Android Java/NDK/APK build: pending GitHub Actions for final source commit.
- Android boundary execution, emulator, and physical phone: not run. The known KVM emulator issue is not repeated.
- Local `javac`, Android SDK, NDK, Gradle, and adb were unavailable; no local APK execution or device measurements are claimed.

Final commit and APK hashes are recorded in the submission manifest after the commit-matched CI artifact is verified.
