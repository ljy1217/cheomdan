package org.att2.worker1;

import java.nio.ByteBuffer;

/** Minimal JNI boundary prototype. This source was not built in 첨단2-2. */
public final class NativeBatch {
    static {
        System.loadLibrary("att2_batch_jni");
    }

    private NativeBatch() {}

    /** Baseline API: one native transition and one Java byte[] for each record. */
    public static native byte[] digestOne(byte[] record);

    /** Candidate API: one native transition for a direct buffer plus record ranges. */
    public static native byte[] digestBatch(
            ByteBuffer directInput, int[] offsets, int[] lengths);
}
