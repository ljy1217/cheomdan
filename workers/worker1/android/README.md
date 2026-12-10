# Android JNI ABI scaffold

This directory adds JNI entry points for the same per-record and fixed-stride SHA-256 APIs tested by the host harness. It does not add or change a hashing algorithm.

- `NativeBatch.digestOne(byte[])` is the one-call-per-record reference path and returns one 32-byte SHA-256 digest.
- `NativeBatch.digestFixedBatch(ByteBuffer input, ByteBuffer output, int recordCount, int recordBytes)` is the candidate batch path. It returns `void`; the caller owns and may reuse both direct buffers. Native code writes concatenated 32-byte digests directly into `output` in input record order.
- Java and JNI validate direct buffers, output writability, input/output capacity, nonnegative count, positive stride, safe length multiplication, non-overlapping buffer ranges, and the existing 16 MiB input/output caps before hashing. Invalid arguments throw `IllegalArgumentException`; backend failures surface as `IllegalStateException`.
- The batch path avoids a native output staging allocation and a Java byte-array return/copy. This is a source-level allocation reduction; device-specific timing, memory, thermal, and power effects require Android runtime measurements.

## NDK ARM64 cross-build

`build-android-arm64.sh` follows the existing 첨단2-2 ARM64 build recipe: NDK 27.3.13750724, Android API 26, OpenSSL 3.5.10, archive SHA-256 `809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03`, and static `libcrypto.a`. It checks the downloaded archive digest, invokes CMake using the NDK toolchain, links the shared batch core, and verifies that the output ELF machine is AArch64.

On a Linux x64 CI runner with NDK 27.3.13750724 installed at the conventional SDK path (or with `ANDROID_NDK_ROOT` set), run:

```sh
cd workers/worker1
./android/build-android-arm64.sh
```

Required runner tools are Bash, curl, tar, sha256sum, make, Perl, CMake 3.22+, and NDK 27.3.13750724. The script emits `ANDROID_NDK_CROSS_COMPILE_PASS` and the `.so` artifact path on a successful ABI build. This step is suitable for a CI job that checks out this deliverable and invokes the script. Preserve the full build log as a CI artifact.

## What a successful build means

An NDK cross-build and AArch64 ELF check confirm that the native library compiles and links for the Android arm64-v8a ABI. They do **not** execute JNI, compile the Java class as part of an Android app, validate APK packaging, or establish runtime compatibility/performance on a phone. Phone runtime requires an Android app/test APK that loads this library, packages its matching arm64-v8a `.so`, calls both methods, compares all digest bytes, and handles invalid-input cases on a physical device or emulator. Battery and thermal testing is a separate step and is not included here.

The current host does not have CMake, Android NDK/SDK, adb, or a Java/JNI toolchain. Therefore the new wrapper and NDK build remain uncompiled and unrun in this work session. There is no claim that the cross-build or device runtime has passed.

## Preserved 첨단2-9 limits and 첨단2-10 output path

The existing 16 MiB caps remain authoritative. The host self-test covers inclusive input/output sizing and rejects the first output byte above the cap. Android runtime guard tests also cover values above the single-record and batch-output caps; those guards are called by the benchmark activity and are not considered executed until the APK runs on Android.

The output remains a caller-owned direct `ByteBuffer`; callers may reuse it and read its remaining bytes without converting to a heap array. The runtime benchmark compares contents against the one-call-per-record baseline. This removes the explicit output byte-array plus possible ART array-copy path; device-specific direct-memory behavior still needs a physical Android measurement.
