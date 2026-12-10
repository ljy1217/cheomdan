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

    /** Candidate JNI shape: invoke once for packed fixed-width records in a direct buffer. */
    public static native byte[] digestFixedBatch(
            ByteBuffer directInput, int recordCount, int recordBytes);
}
