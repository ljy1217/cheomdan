# 첨단2-10 development and test record

## Source and scope

- Starting source: 첨단2-9 commit `ec442d687892bb9bcab7761460199c81c5d978aa`.
- Work branch: `worker1/att2-10-memory-bounded-jni-merkle`.
- Final source commit: `91e36a3bf7522d6ef8fe7e76e7f752614aa8024c`.
- The task retained existing JNI and Merkle resource limits; it did not repeat 첨단2-8 integration or 2-9 cap implementation.

## Implemented source paths

The JNI fixed-stride batch API writes into a caller-owned reusable direct output buffer. Java and JNI check count, stride, arithmetic, direct-buffer capacity, overlap, writability, and the existing 16 MiB input/output caps before hashing. The one-call-per-record API remains the byte-for-byte baseline.

The canonical A2MF v1 parser accepts immutable byte strings, checks the overall wire size and framing before creating entry objects, and returns read-only views of leaf payloads. The existing tree, leaf, batch, and frontier caps remain authoritative.

## 첨단2-10 wire benchmark note

The original 첨단2-10 comparison measured the bounded copying decoder with the compact object verifier, but `verify_frontier_bytes` called the dictionary verifier. The inputs and hash counts matched, but the verifier implementations differed, so these timings are retained as historical results and are not a parser-only comparison. 첨단2-11 routes the byte API to the compact verifier and reruns the benchmark with the same verifier on both parser paths.

The earlier measured large-input case (4,096 leaves × 4 KiB) reported 28.20 ms and 18,317,686 traced bytes for copy decoding, versus 22.49 ms and 1,837,922 bytes for the byte API. This is a Linux host measurement and does not establish Android or phone performance.

## CI evidence and limits

- Worker 1 native/NDK CI run `48557392462`: passed.
- Worker 2 x86_64 and ARM64 Linux CI run `48557392438`: 14 unit tests and benchmark passed on each architecture.
- Android workflow `48558415147` built a debug APK from final source commit `91e36a3bf7522d6ef8fe7e76e7f752614aa8024c`; arm64-v8a and x86_64 JNI libraries were packaged.
- APK: 12,660,500 bytes; SHA-256 `108a1e05b439690bdb9dca709bc48a90c2b0756b1cddb6790bbae3d7630d6dcc`.
- Emulator, physical phone, thermal, and battery tests were not run. The known KVM limitation was not retried.
- The recorded 7.6% capped-verifier overhead was not claimed eliminated; required validation checks remain.
