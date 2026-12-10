package org.att23.worker1;

import java.nio.ByteBuffer;

/** JNI boundary used by the fixed-stride prototype; Android build is separate from host timing. */
public final class NativeBatch {
    static {
        System.loadLibrary("att23_stride_jni");
    }

    /** Maximum input bytes accepted by one fixed-width batch call. */
    public static final int MAX_RECORD_INPUT_BYTES = 16 * 1024 * 1024;
    public static final int MAX_BATCH_INPUT_BYTES = 16 * 1024 * 1024;
    /** Maximum output bytes accepted by one fixed-width batch call. */
    public static final int MAX_BATCH_OUTPUT_BYTES = 16 * 1024 * 1024;

    private NativeBatch() {}

    /** Baseline JNI shape: invoke once for each heap byte array. */
    public static native byte[] digestOne(byte[] record);

    /** Candidate JNI shape: one JNI call and direct input/output buffers per batch. */
    public static void digestFixedBatch(
            ByteBuffer directInput, ByteBuffer directOutput, int recordCount, int recordBytes) {
        if (directInput == null || directOutput == null || !directInput.isDirect()
                || !directOutput.isDirect() || directOutput.isReadOnly()
                || recordCount < 0 || recordBytes <= 0)
            throw new IllegalArgumentException("writable direct buffers, nonnegative count, and positive record size are required");
        if (recordCount > Integer.MAX_VALUE / 32)
            throw new IllegalArgumentException("batch output size overflow");
        long inputBytes = (long) recordCount * (long) recordBytes;
        long outputBytes = (long) recordCount * 32L;
        if (inputBytes > MAX_BATCH_INPUT_BYTES || outputBytes > MAX_BATCH_OUTPUT_BYTES)
            throw new IllegalArgumentException("batch exceeds byte limits");
        if (inputBytes > directInput.capacity() || outputBytes > directOutput.capacity())
            throw new IllegalArgumentException("fixed-width records exceed direct buffer capacity");
        digestFixedBatchInto(directInput, directOutput, recordCount, recordBytes);
        directOutput.position(0);
        directOutput.limit((int) outputBytes);
    }

    private static native void digestFixedBatchInto(
            ByteBuffer directInput, ByteBuffer directOutput, int recordCount, int recordBytes);
}
