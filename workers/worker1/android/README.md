# Android JNI ABI scaffold

This directory adds JNI entry points for the same per-record and fixed-stride SHA-256 APIs tested by the host harness. It does not add or change a hashing algorithm.

- `NativeBatch.digestOne(byte[])`: intended one JNI entry per record.
- `NativeBatch.digestFixedBatch(ByteBuffer, count, recordBytes)`: one JNI entry for direct packed input and direct output buffers. The caller reuses its direct output buffer; the Java boundary checks the existing byte caps and both buffer capacities before native work. Native code writes digests directly to that output; it does not allocate a second output staging buffer or ask ART to copy a byte array.
- Both return a Java `byte[]` containing concatenated 32-byte digests in record order. The caller splits it into records.
- A single `byte[]` record is capped at 16 MiB before `GetByteArrayElements`. A fixed batch is capped at 16 MiB input and 16 MiB output, with multiplication and JNI signed-size checks before creating its output array. Invalid count, stride, buffer type/capacity, and either byte cap are rejected. A VM failure acquiring array elements is returned with its pending exception; digest/backend failures surface as `IllegalStateException`.

For batch output, native code writes through GetByteArrayElements on the newly created result. Success releases with mode 0 (commit), and a digest failure releases with JNI_ABORT before returning no array. This removes the wrapper's explicit native output malloc and SetByteArrayRegion copy. JNI may return direct Java array storage or a temporary VM copy, so the total allocation/copy reduction depends on ART and has not been measured here. See ../REPORT.md for the source review and isolated host C staging control.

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

The input byte cap remains the existing 16 MiB value. 첨단2-9 added the per-record JNI cap and 16 MiB output cap for fixed-stride batches. 첨단2-10 preserves those limits and writes results into a caller-owned reusable direct output buffer. This prevents small records from requesting a much larger output array than the input size. The host self-test covers inclusive input/output sizing and rejects the first output byte above the cap. Android runtime guard tests also cover one byte above the single-record and batch-output caps; those guards require an APK run and are not considered passed until executed on Android.

The output remains a caller-owned direct `ByteBuffer`; callers may reuse it and read its remaining bytes without converting to a heap array. The runtime benchmark compares contents against the one-call-per-record baseline. This removes the explicit output byte-array plus possible ART array-copy path; device-specific direct-memory behavior still needs a physical Android measurement.
