package org.att23.worker1.runtime;

import android.util.Log;

import org.att23.worker1.NativeBatch;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Locale;

/** Input preparation, digest-path dispatch, and correctness guard checks. */
final class BenchmarkOperations {
    private static final String TAG = "Att27Bench";

    private BenchmarkOperations() {}

    static byte[] executeMode(String mode, byte[][] records, ByteBuffer direct, int count,
                              int width, int repeats, String[] modes) {
        byte[] output = null;
        for (int r = 0; r < repeats; r++) {
            if (mode.equals(modes[0])) {
                output = baseline(records);
            } else if (mode.equals(modes[1])) {
                direct.position(0);
                output = NativeBatch.digestFixedBatch(direct, count, width);
            } else {
                direct.clear();
                for (byte[] record : records) direct.put(record);
                direct.flip();
                output = NativeBatch.digestFixedBatch(direct, count, width);
            }
        }
        return output;
    }

    static byte[] baseline(byte[][] records) {
        byte[] output = new byte[records.length * 32];
        for (int i = 0; i < records.length; i++) {
            byte[] digest = NativeBatch.digestOne(records[i]);
            System.arraycopy(digest, 0, output, i * 32, digest.length);
        }
        return output;
    }

    static byte[][] makeRecords(int count, int width) {
        byte[][] records = new byte[count][width];
        for (int i = 0; i < count; i++)
            for (int j = 0; j < width; j++) records[i][j] = (byte) (i * 31 + j * 17 + width);
        return records;
    }

    static ByteBuffer pack(byte[][] records) {
        int width = records.length == 0 ? 32 : records[0].length;
        ByteBuffer buffer = ByteBuffer.allocateDirect(records.length * width).order(ByteOrder.nativeOrder());
        for (byte[] record : records) buffer.put(record);
        buffer.flip();
        return buffer;
    }

    static void runGuardTests() {
        require(hex(NativeBatch.digestOne(new byte[0])).equals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"), "SHA-256 empty vector");
        require(NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(0), 0, 32).length == 0, "zero batch");
        expectIllegal(() -> NativeBatch.digestFixedBatch(null, 0, 32), "null buffer");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocate(32), 1, 32), "heap buffer");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(32), -1, 32), "negative count");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(32), 1, 0), "zero width");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(31), 1, 32), "short capacity");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(0), 2, Integer.MAX_VALUE), "input multiplication overflow/cap");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(0), Integer.MAX_VALUE / 32 + 1, 32), "output overflow");
        expectIllegal(() -> NativeBatch.digestOne(null), "null baseline input");
        expectIllegal(() -> NativeBatch.digestOne(new byte[NativeBatch.MAX_RECORD_INPUT_BYTES + 1]),
                "single input above cap");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(0), 1,
                NativeBatch.MAX_BATCH_INPUT_BYTES + 1), "input above cap");
        int tooManyOutputs = NativeBatch.MAX_BATCH_OUTPUT_BYTES / 32 + 1;
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(tooManyOutputs),
                tooManyOutputs, 1), "output above cap before allocation");

        byte[] boundaryInput = new byte[NativeBatch.MAX_BATCH_INPUT_BYTES];
        Arrays.fill(boundaryInput, (byte) 0x5a);
        ByteBuffer boundary = ByteBuffer.allocateDirect(NativeBatch.MAX_BATCH_INPUT_BYTES);
        boundary.put(boundaryInput).flip();
        byte[] boundaryBaseline = NativeBatch.digestOne(boundaryInput);
        byte[] boundaryBatch = NativeBatch.digestFixedBatch(boundary, 1, NativeBatch.MAX_BATCH_INPUT_BYTES);
        require(Arrays.equals(boundaryBaseline, boundaryBatch), "input cap boundary output mismatch");
        Log.i(TAG, "ATT29_CAP_TESTS=PASS input_max_bytes=" + NativeBatch.MAX_BATCH_INPUT_BYTES
                + " output_max_bytes=" + NativeBatch.MAX_BATCH_OUTPUT_BYTES);
    }

    static void expectIllegal(Runnable operation, String label) {
        try {
            operation.run();
            throw new IllegalStateException("expected IllegalArgumentException: " + label);
        } catch (IllegalArgumentException expected) {
            // Expected strict rejection.
        }
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }
}
