package org.att23.worker1.runtime;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Durable private-app storage for the report and raw/summary CSV evidence. */
final class BenchmarkResultStore {
    private final Context context;

    BenchmarkResultStore(Context context) {
        this.context = context.getApplicationContext();
    }

    File resultFile() {
        return new File(context.getFilesDir(), "att211-result.txt");
    }

    void saveReport(String text) throws Exception {
        saveText(resultFile(), text);
    }

    void saveCsvs(String raw, String summary) throws Exception {
        File directory = context.getFilesDir();
        saveText(new File(directory, "att211-raw.csv"), raw);
        saveText(new File(directory, "att211-summary.csv"), summary);
    }

    private static void saveText(File file, String text) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("cannot create result directory");
        }
        try (FileOutputStream stream = new FileOutputStream(file, false)) {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
        }
    }
}
