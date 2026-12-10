package org.att23.worker1.runtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure aggregation of the measurement samples; does not change timed code paths. */
final class BenchmarkStatistics {
    private BenchmarkStatistics() {}

    static long maxPssDelta(List<Sample> samples) {
        long value = Long.MIN_VALUE;
        for (Sample sample : samples) value = Math.max(value, sample.deltaPssKiB);
        return value;
    }

    static long median(List<Sample> samples, boolean wall) {
        List<Long> values = new ArrayList<>();
        for (Sample sample : samples) values.add(wall ? sample.wallNs : sample.cpuNs);
        Collections.sort(values);
        return values.get(values.size() / 2);
    }

    static long min(List<Sample> samples, boolean wall) {
        long value = Long.MAX_VALUE;
        for (Sample sample : samples) value = Math.min(value, wall ? sample.wallNs : sample.cpuNs);
        return value;
    }

    static long max(List<Sample> samples, boolean wall) {
        long value = Long.MIN_VALUE;
        for (Sample sample : samples) value = Math.max(value, wall ? sample.wallNs : sample.cpuNs);
        return value;
    }

    static final class Sample {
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
}
