package org.att23.worker1;

import java.nio.ByteBuffer;

/** JNI boundary used by the fixed-stride prototype; Android build is separate from host timing. */
public final class NativeBatch {
    static {
        System.loadLibrary("att23_stride_jni");
    }

    private NativeBatch() {}

    /** Baseline JNI shape: invoke once for each heap byte array. */
    public static native byte[] digestOne(byte[] record);

    /** Candidate JNI shape: invoke once for packed fixed-width records in a direct buffer. */
    public static native byte[] digestFixedBatch(
            ByteBuffer directInput, int recordCount, int recordBytes);
}
