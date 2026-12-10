package org.att23.worker1.runtime;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.PowerManager;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.att23.worker1.NativeBatch;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** On-device comparison only. Emulator and physical-device results must be labeled separately. */
public final class BenchmarkActivity extends Activity {
    private static final String TAG = "Att27Bench";
    private static final int[] WIDTHS = {32, 80, 256};
    private static final int[] COUNTS = {1, 8, 64};
    private static final int WARMUPS = 5;
    private static final int TRIALS = 15;
    private static final int REPEATS_PER_TRIAL = 16;
    private static final int PSS_REPEATS = 64;
    private static final String[] MODES = {"baseline_one_call_per_record", "batch_reused_input", "batch_pack_each_trial"};

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView output;
    private Button runButton;
    private Button copyButton;
    private String lastReport = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(makeUi());
        if (getIntent().getBooleanExtra("autorun", false)) {
            runButton.post(this::startRun);
        }
    }

    private LinearLayout makeUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        TextView title = new TextView(this);
        title.setText("SHA-256 Android 실기기 시험\n기준 단건 JNI와 묶음 JNI를 같은 입력으로 비교합니다.");
        title.setTextSize(18f);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        runButton = new Button(this);
        runButton.setText("시험 시작");
        runButton.setOnClickListener(v -> startRun());
        root.addView(runButton, new LinearLayout.LayoutParams(-1, -2));

        copyButton = new Button(this);
        copyButton.setText("결과 복사");
        copyButton.setEnabled(false);
        copyButton.setOnClickListener(v -> copyResults());
        root.addView(copyButton, new LinearLayout.LayoutParams(-1, -2));

        output = new TextView(this);
        output.setTextSize(12f);
        output.setText("모델=" + Build.MODEL + "  API=" + Build.VERSION.SDK_INT + "\n");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(output);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private void startRun() {
        runButton.setEnabled(false);
        copyButton.setEnabled(false);
        output.setText("시험 중…\n");
        executor.execute(() -> {
            String report;
            try {
                report = runSuite();
                lastReport = report;
                saveReport(report);
                Log.i(TAG, "ATT27_SUITE=PASS");
            } catch (Throwable error) {
                report = "ATT27_SUITE=FAIL " + error.getClass().getName() + ": " + error.getMessage() + "\n";
                Log.e(TAG, report, error);
                lastReport = report;
            }
            final String finalReport = report;
            runOnUiThread(() -> {
                output.setText(finalReport);
                runButton.setEnabled(true);
                copyButton.setEnabled(!lastReport.isEmpty());
            });
        });
    }

    private String runSuite() throws Exception {
        StringBuilder raw = new StringBuilder();
        StringBuilder summary = new StringBuilder();
        String environment = "device_type=" + (isProbablyEmulator() ? "emulator" : "physical_or_unknown")
                + ",model=" + Build.MODEL + ",sdk=" + Build.VERSION.SDK_INT
                + ",abi=" + Build.SUPPORTED_ABIS[0];
        BatterySnapshot batteryBefore = batterySnapshot();
        String thermalBefore = thermalStatus();
        raw.append("# ").append(environment).append('\n');
        raw.append("# warmups=").append(WARMUPS).append(",trials=").append(TRIALS)
                .append(",repeats_per_trial=").append(REPEATS_PER_TRIAL)
                .append(",pss_repeats=").append(PSS_REPEATS).append('\n');
        raw.append("record_bytes,records,trial,mode,repetitions,jni_calls,wall_ns,cpu_ns,pss_start_kib,pss_peak_kib,pss_peak_delta_kib,outputs_equal\n");
        summary.append("record_bytes,records,mode,trials,median_wall_ns_per_batch,min_wall_ns_per_batch,max_wall_ns_per_batch,median_cpu_ns_per_batch,min_cpu_ns_per_batch,max_cpu_ns_per_batch,max_sampled_pss_delta_kib\n");

        for (int width : WIDTHS) {
            for (int count : COUNTS) {
                byte[][] records = makeRecords(count, width);
                byte[] expected = baseline(records);
                ByteBuffer direct = pack(records);
                require(Arrays.equals(expected, NativeBatch.digestFixedBatch(direct, count, width)),
                        "baseline/candidate mismatch before timing: width=" + width + " count=" + count);

                for (int i = 0; i < WARMUPS; i++) {
                    for (String mode : orderFor(i)) {
                        byte[] got = executeMode(mode, records, direct, count, width, 1);
                        require(Arrays.equals(expected, got), "warmup output mismatch: " + mode);
                    }
                }

                Map<String, List<Sample>> samples = new HashMap<>();
                for (String mode : MODES) samples.put(mode, new ArrayList<>());
                for (int trial = 1; trial <= TRIALS; trial++) {
                    for (String mode : orderFor(trial)) {
                        long wallStart = System.nanoTime();
                        long cpuStart = Debug.threadCpuTimeNanos();
                        byte[] got = executeMode(mode, records, direct, count, width, REPEATS_PER_TRIAL);
                        long cpuEnd = Debug.threadCpuTimeNanos();
                        long wallEnd = System.nanoTime();
                        boolean equal = Arrays.equals(expected, got);
                        require(equal, "timed output mismatch: " + mode + " trial=" + trial);
                        long calls = mode.equals(MODES[0]) ? (long) count * REPEATS_PER_TRIAL : REPEATS_PER_TRIAL;
                        MemorySample memory = measurePeakPss(mode, records, direct, count, width,
                                PSS_REPEATS, expected);
                        Sample sample = new Sample((wallEnd - wallStart) / REPEATS_PER_TRIAL,
                                (cpuEnd - cpuStart) / REPEATS_PER_TRIAL,
                                memory.startPssKiB, memory.peakPssKiB, memory.deltaPssKiB);
                        samples.get(mode).add(sample);
                        raw.append(width).append(',').append(count).append(',').append(trial).append(',')
                                .append(mode).append(',').append(REPEATS_PER_TRIAL).append(',').append(calls).append(',')
                                .append(sample.wallNs).append(',').append(sample.cpuNs).append(',')
                                .append(sample.startPssKiB).append(',').append(sample.peakPssKiB).append(',')
                                .append(sample.deltaPssKiB).append(',').append(equal).append('\n');
                    }
                }
                for (String mode : MODES) {
                    List<Sample> list = samples.get(mode);
                    summary.append(width).append(',').append(count).append(',').append(mode).append(',').append(list.size()).append(',')
                            .append(median(list, true)).append(',').append(min(list, true)).append(',').append(max(list, true)).append(',')
                            .append(median(list, false)).append(',').append(min(list, false)).append(',').append(max(list, false)).append(',')
                            .append(maxPssDelta(list)).append('\n');
                }
            }
        }

        runGuardTests();
        BatterySnapshot batteryAfter = batterySnapshot();
        String thermalAfter = thermalStatus();
        raw.append("# battery_start_level=").append(batteryBefore.level).append(";battery_end_level=").append(batteryAfter.level)
                .append(";battery_start_temp_c=").append(batteryBefore.temperatureC).append(";battery_end_temp_c=").append(batteryAfter.temperatureC)
                .append(";thermal_start=").append(thermalBefore).append(";thermal_end=").append(thermalAfter).append('\n');

        String all = "첨단2-7 Android 시험\n" + environment + "\n"
                + "무결성: 단건 baseline과 묶음 후보 출력이 모든 조합에서 동일\n"
                + "시험 조합: 3 record 길이 × 3 batch 수 × 15회 × 3 방식\n"
                + "속도 비교는 기기/에뮬레이터 내부 결과이며 배터리 절감 추정으로 변환하지 않음\n"
                + "결과 파일: " + resultFile().getAbsolutePath() + "\n\n요약 CSV:\n" + summary
                + "\n원시 CSV: " + resultFile().getName() + "\n";
        Log.i(TAG, raw.toString());
        Log.i(TAG, "ATT27_SUMMARY_BEGIN\n" + summary + "ATT27_SUMMARY_END");
        // Save both CSVs after tests to preserve the raw, unrounded nanosecond samples.
        saveText(new File(resultFile().getParentFile(), "att27-raw.csv"), raw.toString());
        saveText(new File(resultFile().getParentFile(), "att27-summary.csv"), summary.toString());
        return all;
    }

    private void runGuardTests() {
        require(hex(NativeBatch.digestOne(new byte[0])).equals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"), "SHA-256 empty vector");
        require(NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(0), 0, 32).length == 0, "zero batch");
        expectIllegal(() -> NativeBatch.digestFixedBatch(null, 0, 32), "null buffer");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocate(32), 1, 32), "heap buffer");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(32), -1, 32), "negative count");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(32), 1, 0), "zero width");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(31), 1, 32), "short capacity");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(0),
                2, Integer.MAX_VALUE), "input multiplication overflow/cap");
        expectIllegal(() -> NativeBatch.digestFixedBatch(ByteBuffer.allocateDirect(0),
                Integer.MAX_VALUE / 32 + 1, 32), "output overflow");
        expectIllegal(() -> NativeBatch.digestOne(null), "null baseline input");
        expectIllegal(() -> NativeBatch.digestFixedBatch(
                ByteBuffer.allocateDirect(0), 1, NativeBatch.MAX_BATCH_INPUT_BYTES + 1),
                "input above cap");

        byte[] boundaryInput = new byte[NativeBatch.MAX_BATCH_INPUT_BYTES];
        Arrays.fill(boundaryInput, (byte) 0x5a);
        ByteBuffer boundary = ByteBuffer.allocateDirect(NativeBatch.MAX_BATCH_INPUT_BYTES);
        boundary.put(boundaryInput).flip();
        byte[] boundaryBaseline = NativeBatch.digestOne(boundaryInput);
        byte[] boundaryBatch = NativeBatch.digestFixedBatch(
                boundary, 1, NativeBatch.MAX_BATCH_INPUT_BYTES);
        require(Arrays.equals(boundaryBaseline, boundaryBatch), "input cap boundary output mismatch");
        Log.i(TAG, "ATT27_CAP_TESTS=PASS input_max_bytes=" + NativeBatch.MAX_BATCH_INPUT_BYTES);
    }

    private MemorySample measurePeakPss(String mode, byte[][] records, ByteBuffer direct,
                                        int count, int width, int repeats, byte[] expected) {
        PeakPssSampler sampler = new PeakPssSampler();
        try {
            for (int i = 0; i < repeats; i++) {
                byte[] got = executeMode(mode, records, direct, count, width, 1);
                require(Arrays.equals(expected, got), "memory-pass output mismatch: " + mode);
            }
        } finally {
            sampler.stop();
        }
        return new MemorySample(sampler.startPssKiB, sampler.peakPssKiB);
    }

    private byte[] executeMode(String mode, byte[][] records, ByteBuffer direct, int count, int width, int repeats) {
        byte[] output = null;
        for (int r = 0; r < repeats; r++) {
            if (mode.equals(MODES[0])) {
                output = baseline(records);
            } else if (mode.equals(MODES[1])) {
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

    private static byte[] baseline(byte[][] records) {
        byte[] output = new byte[records.length * 32];
        for (int i = 0; i < records.length; i++) {
            byte[] digest = NativeBatch.digestOne(records[i]);
            System.arraycopy(digest, 0, output, i * 32, digest.length);
        }
        return output;
    }

    private static byte[][] makeRecords(int count, int width) {
        byte[][] records = new byte[count][width];
        for (int i = 0; i < count; i++)
            for (int j = 0; j < width; j++) records[i][j] = (byte) (i * 31 + j * 17 + width);
        return records;
    }

    private static ByteBuffer pack(byte[][] records) {
        int width = records.length == 0 ? 32 : records[0].length;
        ByteBuffer b = ByteBuffer.allocateDirect(records.length * width).order(ByteOrder.nativeOrder());
        for (byte[] record : records) b.put(record);
        b.flip();
        return b;
    }

    private String saveReport(String text) throws Exception {
        File out = resultFile();
        saveText(out, text);
        return out.getAbsolutePath();
    }

    private void saveText(File file, String text) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IllegalStateException("cannot create result directory");
        try (FileOutputStream stream = new FileOutputStream(file, false)) {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
        }
    }

    private File resultFile() {
        return new File(getFilesDir(), "att27-result.txt");
    }

    private void copyResults() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("첨단2-7 결과", lastReport));
        output.append("\n결과 요약을 클립보드에 복사했습니다.\n");
    }

    private BatterySnapshot batterySnapshot() {
        Intent intent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) return new BatterySnapshot(-1, -1.0f);
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int percent = level < 0 || scale <= 0 ? -1 : (100 * level / scale);
        int tenthsC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
        return new BatterySnapshot(percent, tenthsC < 0 ? -1.0f : tenthsC / 10.0f);
    }

    private String thermalStatus() {
        if (Build.VERSION.SDK_INT < 29) return "API_UNAVAILABLE";
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm == null ? "UNAVAILABLE" : Integer.toString(pm.getCurrentThermalStatus());
    }

    private boolean isProbablyEmulator() {
        return Build.FINGERPRINT.startsWith("generic") || Build.MODEL.toLowerCase(Locale.ROOT).contains("emulator")
                || Build.HARDWARE.toLowerCase(Locale.ROOT).contains("goldfish") || Build.HARDWARE.toLowerCase(Locale.ROOT).contains("ranchu");
    }

    private static String[] orderFor(int index) {
        String[] order = MODES.clone();
        int shift = index % order.length;
        return new String[] {order[shift], order[(shift + 1) % order.length], order[(shift + 2) % order.length]};
    }

    private static long maxPssDelta(List<Sample> samples) {
        long value = Long.MIN_VALUE;
        for (Sample s : samples) value = Math.max(value, s.deltaPssKiB);
        return value;
    }

    private static long median(List<Sample> samples, boolean wall) {
        List<Long> values = new ArrayList<>();
        for (Sample s : samples) values.add(wall ? s.wallNs : s.cpuNs);
        Collections.sort(values);
        return values.get(values.size() / 2);
    }

    private static long min(List<Sample> samples, boolean wall) {
        long value = Long.MAX_VALUE;
        for (Sample s : samples) value = Math.min(value, wall ? s.wallNs : s.cpuNs);
        return value;
    }

    private static long max(List<Sample> samples, boolean wall) {
        long value = Long.MIN_VALUE;
        for (Sample s : samples) value = Math.max(value, wall ? s.wallNs : s.cpuNs);
        return value;
    }

    private static void expectIllegal(Runnable operation, String label) {
        try {
            operation.run();
            throw new IllegalStateException("expected IllegalArgumentException: " + label);
        } catch (IllegalArgumentException expected) {
            // Expected strict rejection.
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private static final class Sample {
        final long wallNs;
        final long cpuNs;
        final long startPssKiB;
        final long peakPssKiB;
        final long deltaPssKiB;
        Sample(long wallNs, long cpuNs, long startPssKiB, long peakPssKiB, long deltaPssKiB) {
            this.wallNs = wallNs;
            this.cpuNs = cpuNs;
            this.startPssKiB = startPssKiB;
            this.peakPssKiB = peakPssKiB;
            this.deltaPssKiB = deltaPssKiB;
        }
    }

    private static final class MemorySample {
        final long startPssKiB;
        final long peakPssKiB;
        final long deltaPssKiB;
        MemorySample(long startPssKiB, long peakPssKiB) {
            this.startPssKiB = startPssKiB;
            this.peakPssKiB = peakPssKiB;
            this.deltaPssKiB = Math.max(0, peakPssKiB - startPssKiB);
        }
    }

    /** Samples process PSS outside the timed section; this is sampled peak, not allocation volume. */
    private static final class PeakPssSampler {
        final long startPssKiB;
        volatile long peakPssKiB;
        private volatile boolean running = true;
        private final Thread thread;

        PeakPssSampler() {
            Debug.MemoryInfo initial = new Debug.MemoryInfo();
            Debug.getMemoryInfo(initial);
            startPssKiB = initial.getTotalPss();
            peakPssKiB = startPssKiB;
            thread = new Thread(() -> {
                Debug.MemoryInfo sample = new Debug.MemoryInfo();
                while (running) {
                    Debug.getMemoryInfo(sample);
                    long pss = sample.getTotalPss();
                    if (pss > peakPssKiB) peakPssKiB = pss;
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException stop) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }, "att27-pss-sampler");
            thread.setDaemon(true);
            thread.start();
        }

        void stop() {
            running = false;
            thread.interrupt();
            try {
                thread.join(1000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final class BatterySnapshot {
        final int level;
        final float temperatureC;
        BatterySnapshot(int level, float temperatureC) { this.level = level; this.temperatureC = temperatureC; }
    }
}
