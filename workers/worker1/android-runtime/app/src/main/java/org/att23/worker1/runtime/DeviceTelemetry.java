package org.att23.worker1.runtime;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Debug;
import android.os.PowerManager;

/** Device-only battery, thermal, emulator, and sampled PSS observations. */
final class DeviceTelemetry {
    private DeviceTelemetry() {}

    static BatterySnapshot batterySnapshot(Context context) {
        Intent intent = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) return new BatterySnapshot(-1, -1.0f);
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int percent = level < 0 || scale <= 0 ? -1 : (100 * level / scale);
        int tenthsC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
        return new BatterySnapshot(percent, tenthsC < 0 ? -1.0f : tenthsC / 10.0f);
    }

    static String thermalStatus(Context context) {
        if (Build.VERSION.SDK_INT < 29) return "API_UNAVAILABLE";
        PowerManager manager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return manager == null ? "UNAVAILABLE" : Integer.toString(manager.getCurrentThermalStatus());
    }

    static boolean isProbablyEmulator() {
        return Build.FINGERPRINT.startsWith("generic")
                || Build.MODEL.toLowerCase(java.util.Locale.ROOT).contains("emulator")
                || Build.HARDWARE.toLowerCase(java.util.Locale.ROOT).contains("goldfish")
                || Build.HARDWARE.toLowerCase(java.util.Locale.ROOT).contains("ranchu");
    }

    static PssSample measurePeakPss(Runnable measuredWork) {
        PeakPssSampler sampler = new PeakPssSampler();
        try {
            measuredWork.run();
        } finally {
            sampler.stop();
        }
        return new PssSample(sampler.startPssKiB, sampler.peakPssKiB);
    }

    static final class BatterySnapshot {
        final int level;
        final float temperatureC;
        BatterySnapshot(int level, float temperatureC) {
            this.level = level;
            this.temperatureC = temperatureC;
        }
    }

    static final class PssSample {
        final long startPssKiB;
        final long peakPssKiB;
        final long deltaPssKiB;
        PssSample(long startPssKiB, long peakPssKiB) {
            this.startPssKiB = startPssKiB;
            this.peakPssKiB = peakPssKiB;
            this.deltaPssKiB = Math.max(0, peakPssKiB - startPssKiB);
        }
    }

    /** Sampled peak, not allocation volume; sampling remains outside the timed interval. */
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
            }, "att211-pss-sampler");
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
}
