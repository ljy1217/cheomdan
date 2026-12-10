package org.att23.worker1.runtime;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** UI and lifecycle only; measurements and report generation live in collaborators. */
public final class BenchmarkActivity extends Activity {
    private static final String TAG = "Att211Bench";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView output;
    private Button runButton;
    private Button copyButton;
    private volatile String lastReport = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(makeUi());
        if (getIntent().getBooleanExtra("autorun", false)) runButton.post(this::startRun);
    }

    private LinearLayout makeUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        TextView title = new TextView(this);
        title.setText("첨단2 JNI 벤치마크\n단건 기준과 묶음 JNI를 같은 입력으로 비교합니다.\n실행 환경과 기기 정보를 기록하며 unknown은 실기기로 확정하지 않습니다.");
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
                BenchmarkResultStore store = new BenchmarkResultStore(this);
                report = new BenchmarkSuite(this, store).run();
                store.saveReport(report);
                lastReport = report;
                Log.i(TAG, "ATT211_SUITE=PASS");
            } catch (Throwable error) {
                report = "ATT211_SUITE=FAIL " + error.getClass().getName() + ": " + error.getMessage() + "\n";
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

    private void copyResults() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("첨단2-11 벤치마크 결과", lastReport));
        output.append("\n결과 요약을 클립보드에 복사했습니다.\n");
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
