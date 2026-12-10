package org.att23.worker1.runtime;

import android.content.Context;
import android.os.Build;
import android.os.Debug;
import android.util.Log;

import org.att23.worker1.NativeBatch;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Coordinates the 첨단2-10 trial matrix and preserves its output schema. */
final class BenchmarkSuite {
    private static final String TAG = "Att211Bench";
    private static final int[] WIDTHS = {32, 80, 256};
    private static final int[] COUNTS = {1, 8, 64};
    private static final int WARMUPS = 5;
    private static final int TRIALS = 15;
    private static final int REPEATS_PER_TRIAL = 16;
    private static final int PSS_REPEATS = 64;
    private static final String[] MODES = {
            "baseline_one_call_per_record", "batch_reused_input", "batch_pack_each_trial"
    };

    private final Context context;
    private final BenchmarkResultStore resultStore;

    BenchmarkSuite(Context context, BenchmarkResultStore resultStore) {
        this.context = context.getApplicationContext();
        this.resultStore = resultStore;
    }

    String run() throws Exception {
        StringBuilder raw = new StringBuilder();
        StringBuilder summary = new StringBuilder();
        String environment = "device_type=" + (DeviceTelemetry.isProbablyEmulator() ? "emulator" : "physical_or_unknown")
                + ",model=" + Build.MODEL + ",sdk=" + Build.VERSION.SDK_INT
                + ",abi=" + Build.SUPPORTED_ABIS[0];
        DeviceTelemetry.BatterySnapshot batteryBefore = DeviceTelemetry.batterySnapshot(context);
        String thermalBefore = DeviceTelemetry.thermalStatus(context);
        raw.append("# ").append(environment).append('\n');
        raw.append("# warmups=").append(WARMUPS).append(",trials=").append(TRIALS)
                .append(",repeats_per_trial=").append(REPEATS_PER_TRIAL)
                .append(",pss_repeats=").append(PSS_REPEATS).append('\n');
        raw.append("record_bytes,records,trial,mode,repetitions,jni_calls,wall_ns,cpu_ns,pss_start_kib,pss_peak_kib,pss_peak_delta_kib,outputs_equal\n");
        summary.append("record_bytes,records,mode,trials,median_wall_ns_per_batch,min_wall_ns_per_batch,max_wall_ns_per_batch,median_cpu_ns_per_batch,min_cpu_ns_per_batch,max_cpu_ns_per_batch,max_sampled_pss_delta_kib\n");

        for (int width : WIDTHS) {
            for (int count : COUNTS) {
                byte[][] records = BenchmarkOperations.makeRecords(count, width);
                byte[] expected = BenchmarkOperations.baseline(records);
                ByteBuffer direct = BenchmarkOperations.pack(records);
                ByteBuffer directOutput = ByteBuffer.allocateDirect(count * 32);
                NativeBatch.digestFixedBatch(direct, directOutput, count, width);
                BenchmarkOperations.require(BenchmarkOperations.sameBytes(expected, directOutput),
                        "baseline/candidate mismatch before timing: width=" + width + " count=" + count);

                for (int i = 0; i < WARMUPS; i++) {
                    for (String mode : orderFor(i)) {
                        ByteBuffer got = BenchmarkOperations.executeMode(mode, records, direct, directOutput, count, width, 1, MODES);
                        BenchmarkOperations.require(BenchmarkOperations.sameBytes(expected, got), "warmup output mismatch: " + mode);
                    }
                }

                Map<String, List<BenchmarkStatistics.Sample>> samples = new HashMap<>();
                for (String mode : MODES) samples.put(mode, new ArrayList<>());
                for (int trial = 1; trial <= TRIALS; trial++) {
                    for (String mode : orderFor(trial)) {
                        long wallStart = System.nanoTime();
                        long cpuStart = Debug.threadCpuTimeNanos();
                        ByteBuffer got = BenchmarkOperations.executeMode(mode, records, direct, directOutput, count, width,
                                REPEATS_PER_TRIAL, MODES);
                        long cpuEnd = Debug.threadCpuTimeNanos();
                        long wallEnd = System.nanoTime();
                        boolean equal = BenchmarkOperations.sameBytes(expected, got);
                        BenchmarkOperations.require(equal, "timed output mismatch: " + mode + " trial=" + trial);
                        long calls = mode.equals(MODES[0]) ? (long) count * REPEATS_PER_TRIAL : REPEATS_PER_TRIAL;
                        DeviceTelemetry.PssSample memory = DeviceTelemetry.measurePeakPss(() -> {
                            for (int i = 0; i < PSS_REPEATS; i++) {
                                ByteBuffer sampled = BenchmarkOperations.executeMode(mode, records, direct, directOutput, count,
                                        width, 1, MODES);
                                BenchmarkOperations.require(BenchmarkOperations.sameBytes(expected, sampled),
                                        "memory-pass output mismatch: " + mode);
                            }
                        });
                        BenchmarkStatistics.Sample sample = new BenchmarkStatistics.Sample(
                                (wallEnd - wallStart) / REPEATS_PER_TRIAL,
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
                    List<BenchmarkStatistics.Sample> list = samples.get(mode);
                    summary.append(width).append(',').append(count).append(',').append(mode).append(',').append(list.size()).append(',')
                            .append(BenchmarkStatistics.median(list, true)).append(',')
                            .append(BenchmarkStatistics.min(list, true)).append(',')
                            .append(BenchmarkStatistics.max(list, true)).append(',')
                            .append(BenchmarkStatistics.median(list, false)).append(',')
                            .append(BenchmarkStatistics.min(list, false)).append(',')
                            .append(BenchmarkStatistics.max(list, false)).append(',')
                            .append(BenchmarkStatistics.maxPssDelta(list)).append('\n');
                }
            }
        }

        // Run memory-heavy boundary guards after performance/PSS samples so they cannot contaminate them.
        BenchmarkOperations.runGuardTests();
        DeviceTelemetry.BatterySnapshot batteryAfter = DeviceTelemetry.batterySnapshot(context);
        String thermalAfter = DeviceTelemetry.thermalStatus(context);
        raw.append("# battery_start_level=").append(batteryBefore.level).append(";battery_end_level=").append(batteryAfter.level)
                .append(";battery_start_temp_c=").append(batteryBefore.temperatureC).append(";battery_end_temp_c=").append(batteryAfter.temperatureC)
                .append(";thermal_start=").append(thermalBefore).append(";thermal_end=").append(thermalAfter).append('\n');

        String all = "첨단2-11 Android JNI 벤치마크\n" + environment + "\n"
                + "무결성: 단건 baseline과 묶음 후보 출력이 모든 조합에서 동일\n"
                + "시험 조합: 3 record 길이 × 3 batch 수 × 15회 × 3 방식\n"
                + "속도·메모리 비교는 표시된 Android 실행 환경에만 해당하며 휴대폰 전력 절감으로 확대 해석하지 않음\n"
                + "결과 파일: " + resultStore.resultFile().getAbsolutePath() + "\n\n요약 CSV:\n" + summary
                + "\n원시 CSV: att211-raw.csv\n";
        Log.i(TAG, raw.toString());
        Log.i(TAG, "ATT211_SUMMARY_BEGIN\n" + summary + "ATT211_SUMMARY_END");
        resultStore.saveCsvs(raw.toString(), summary.toString());
        return all;
    }

    private static String[] orderFor(int index) {
        String[] order = MODES.clone();
        int shift = index % order.length;
        return new String[]{order[shift], order[(shift + 1) % order.length], order[(shift + 2) % order.length]};
    }
}
