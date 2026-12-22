package com.pocketroar.wired;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static com.pocketroar.wired.StudioColors.*;

public final class SrtLabActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SrtLabSession session;
    private EditText host;
    private Button start, stop;
    private TextView status;
    private boolean destroying;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (!BuildConfig.WIRED_DEBUG_MODE || !BuildConfig.WIRED_SRT_DEBUG
                || (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        StudioUi ui = new StudioUi(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(WINDOW);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(24), ui.dp(32), ui.dp(24), ui.dp(24));
        body.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        scroll.addView(body);
        TextView title = ui.text("Private SRT lab", 23, TEXT);
        ui.heading(title);
        body.addView(title);
        body.addView(ui.text("Trust your local Wi-Fi. Sends only a test pattern and silent audio. "
                + "No camera, mic, credentials, or public platform. Stops after 60 seconds.", 14, SECONDARY));
        host = new EditText(this);
        host.setHint("Listener IPv4 address");
        host.setContentDescription("Listener IPv4 address");
        host.setSingleLine(true);
        host.setSaveEnabled(false);
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        host.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        host.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(15)});
        body.addView(host);
        status = ui.text("Idle. UDP 19000.", 14, TEXT);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        start = ui.button("Start SRT test", StudioUi.Action.PRIMARY);
        stop = ui.button("Stop SRT test", StudioUi.Action.STOP);
        stop.setEnabled(false);
        body.addView(start);
        body.addView(stop);
        start.setOnClickListener(v -> start());
        stop.setOnClickListener(v -> stop());
        setContentView(scroll);
    }

    private void start() {
        if (session != null || destroying) return;
        final SrtLabSession next;
        try { next = new SrtLabSession(this, worker, host.getText().toString()); }
        catch (IllegalArgumentException e) { status.setText(e.getMessage()); return; }
        session = next;
        start.setEnabled(false);
        host.setEnabled(false);
        stop.setEnabled(true);
        next.start(result -> runOnUiThread(() -> {
            if (destroying || session != next) return;
            if (result == SrtLabSession.Result.CONNECTING || result == SrtLabSession.Result.PUBLISHING) {
                if (stop.isEnabled()) status.setText(result.label);
            } else {
                status.setText(result.label);
                session = null;
                host.setEnabled(true);
                stop.setEnabled(false);
                start.setEnabled(true);
            }
        }));
    }

    private void stop() {
        if (session == null) return;
        stop.setEnabled(false);
        status.setText("Stopping SRT test…");
        session.stop();
    }

    @Override protected void onStop() {
        stop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        destroying = true;
        if (session != null) session.stop();
        worker.shutdown();
        super.onDestroy();
    }
}
