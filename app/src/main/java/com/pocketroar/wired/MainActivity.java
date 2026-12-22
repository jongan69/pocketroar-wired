package com.pocketroar.wired;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import java.io.InputStream;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import com.pedro.common.ConnectChecker;
import com.pedro.common.StreamingStatsReport;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.video.VideoSource;
import com.pedro.library.rtmp.RtmpStream;
import com.pedro.encoder.input.gl.render.filters.object.ImageFilterRender;
import static com.pocketroar.wired.StudioColors.*;

public final class MainActivity extends Activity {
    private enum State { IDLE, PREVIEW, READY, CONNECTING, PUBLISHING, RECONNECTING, STOPPED }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private State state = State.IDLE;
    private int generation = 0;
    private boolean labAvailable;
    private RtmpStream engine;
    private TextView headline, stats, deviceStatus, monitorBadge;
    private StudioUi studio;
    private DeviceStatusReader deviceStatusReader;
    private SessionDiagnostics sessionDiagnostics;
    private DeviceReadiness.Snapshot lastDeviceSnapshot;
    private final Runnable pollDeviceStatus = new Runnable() {
        @Override public void run() {
            lastDeviceSnapshot = deviceStatusReader.read();
            if (sessionDiagnostics != null) sessionDiagnostics.device(lastDeviceSnapshot);
            updateDeviceStatus();
            ui.postDelayed(this, 5_000L);
        }
    };
    private SurfaceView preview;
    private Button connect, go, stop, pickOverlay, checkUsb, creatorSetup, saveDestination, forgetDestination, quickLab;
    private Button kickDraft;
    private DestinationVault vault;
    private TextView platformNote;
    private Spinner overlay;
    private Bitmap chosenImage;
    private EditText server, key;
    private Spinner destination, quality;
    private CheckBox pattern, adaptive, reconnect;
    private LabReconnect labReconnect;
    private boolean foreground;
    private int mediaEpoch;
    private Runnable retryDue, retryDeadline;
    private AdaptiveVideoBitrate controller;
    private AdaptiveFramePressure framePressure;
    private int requestedFps;
    private int configuredBitrate, requestedBitrate;
    private long queueBytes;
    private boolean pendingStart, pendingLabStart, everSent, activeSynthetic;
    private long reportedBitrate;
    private static final int PERMS = 72;
    private static final int PICK_GRAPHIC = 73;
    private long lastVideoPackets, lastVideoAt;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_SECURE);
        labAvailable = BuildConfig.WIRED_DEBUG_MODE && (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        vault = new DestinationVault(getApplicationContext());
        studio = new StudioUi(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(WINDOW);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(dp(12) + safe.left, dp(10) + safe.top, dp(12) + safe.right, dp(10) + safe.bottom);
                return insets;
            });
        }

        LinearLayout monitor = new LinearLayout(this);
        monitor.setOrientation(LinearLayout.VERTICAL);
        root.addView(monitor, new LinearLayout.LayoutParams(0, -1, 3.2f));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = studio.text("PR", 12, MINT);
        mark.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        mark.setGravity(Gravity.CENTER);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mark.setBackground(studio.shape(MINT_SHADE, 9, 0));
        header.addView(mark, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView wordmark = studio.text("PocketRoar", 19, TEXT);
        wordmark.setSingleLine(true);
        wordmark.setEllipsize(android.text.TextUtils.TruncateAt.END);
        studio.heading(wordmark);
        LinearLayout.LayoutParams logo = new LinearLayout.LayoutParams(0, -2, 1);
        logo.setMarginStart(dp(9));
        header.addView(wordmark, logo);
        monitorBadge = studio.text("", 11, SECONDARY);
        monitorBadge.setId(R.id.monitor_state);
        monitorBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        monitorBadge.setSingleLine();
        header.addView(monitorBadge, new LinearLayout.LayoutParams(-2, -2));
        monitor.addView(header);
        preview = new SurfaceView(this);
        preview.setId(R.id.camera_monitor);
        preview.setContentDescription("Wired camera preview");
        LinearLayout.LayoutParams surfaceSlot = new LinearLayout.LayoutParams(-1, 0, 1);
        surfaceSlot.topMargin = dp(8);
        surfaceSlot.bottomMargin = dp(7);
        monitor.addView(studio.monitor(preview), surfaceSlot);

        LinearLayout streamDetails = new LinearLayout(this);
        streamDetails.setOrientation(LinearLayout.VERTICAL);
        streamDetails.setMinimumHeight(dp(48));
        streamDetails.setTooltipText("Stream details");
        streamDetails.setOnClickListener(v -> {
            CharSequence metrics = stats.getText();
            new AlertDialog.Builder(this).setTitle("Stream details")
                .setMessage(headline.getText() + (metrics.length() == 0 ? "" : "\n\n" + metrics))
                .setPositiveButton("Close", null).show();
        });
        headline = studio.text("", 13, TEXT);
        headline.setLines(2);
        headline.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headline.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        streamDetails.addView(headline, new LinearLayout.LayoutParams(-1, -2));
        stats = studio.text("", 12, SECONDARY);
        stats.setLines(2);
        stats.setEllipsize(android.text.TextUtils.TruncateAt.END);
        streamDetails.addView(stats, new LinearLayout.LayoutParams(-1, -2));
        monitor.addView(streamDetails, new LinearLayout.LayoutParams(-1, -2));
        deviceStatusReader = new DeviceStatusReader(this);
        deviceStatus = studio.text("", 11, SECONDARY);
        deviceStatus.setId(R.id.device_status);
        // Reserve height so a new warning cannot resize the active preview surface.
        deviceStatus.setLines(2);
        deviceStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        monitor.addView(deviceStatus, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp(11), dp(10), dp(11), dp(10));
        ScrollView settings = new ScrollView(this);
        settings.setId(R.id.studio_settings);
        settings.setBackground(studio.shape(PANEL, 14, STROKE));
        settings.setFillViewport(true);
        settings.addView(options);
        LinearLayout.LayoutParams settingsSlot = new LinearLayout.LayoutParams(0, -1, 2);
        settingsSlot.setMarginStart(dp(12));
        root.addView(settings, settingsSlot);
        TextView setup = studio.text("Setup", 17, TEXT);
        studio.heading(setup);
        options.addView(setup);
        destination = spinner(labAvailable ? new String[]{"Kick","Custom RTMPS","Private Wi-Fi lab","TikTok LIVE · experimental"} :
            new String[]{"Kick","Custom RTMPS"});
        String prior = getSharedPreferences("wired-ui", MODE_PRIVATE).getString("platform","KICK");
        destination.setSelection("CUSTOM".equals(prior) ? 1 : "TIKTOK".equals(prior) && labAvailable ? 3 : 0);
        options.addView(section("DESTINATION"));
        options.addView(destination);
        platformNote = studio.text("", 12, SECONDARY);
        addSpaced(options, platformNote, 5);
        creatorSetup = button("Open creator setup");
        addSpaced(options, creatorSetup, 4);
        creatorSetup.setOnClickListener(v -> {
            if (engine != null) return;
            String url = mode() == StreamPolicy.Mode.KICK ? "https://dashboard.kick.com/channel/stream" :
                mode() == StreamPolicy.Mode.TIKTOK ? "https://livecenter.tiktok.com/activity/obs_onboarding" : null;
            if (url != null) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (RuntimeException ignored) { put("Open the official platform dashboard in your browser."); }
            }
        });
        kickDraft = button(getString(R.string.kick_draft_action));
        kickDraft.setVisibility(View.GONE);
        addSpaced(options, kickDraft, 4);
        kickDraft.setOnClickListener(v -> {
            if (engine == null && mode() == StreamPolicy.Mode.KICK) {
                new KickDraftEditor(this, () -> put(getString(R.string.kick_draft_saved))).show();
            }
        });
        server = field("From platform dashboard", InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        key = field("Encrypted on this device", InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        addCredential(options, "Server URL", server);
        addCredential(options, "Stream key", key);
        LinearLayout credentialsRow = new LinearLayout(this);
        saveDestination = button("Save");
        forgetDestination = button("Forget");
        addAction(credentialsRow, saveDestination, 1, 0);
        addAction(credentialsRow, forgetDestination, 1, 6);
        addSpaced(options, credentialsRow, 6);
        quickLab = button("Connect & start private test");
        quickLab.setVisibility(View.GONE);
        addSpaced(options, quickLab, 6);
        quickLab.setOnClickListener(v -> quickStartLab());
        saveDestination.setOnClickListener(v -> {
            if (!canEditDestination() || !DestinationVault.eligible(mode())) return;
            try { StreamPolicy.endpoint(mode(),server.getText().toString(),key.getText().toString(),labAvailable); }
            catch (IllegalArgumentException e) { put(e.getMessage()); return; }
            put(vault.save(mode(),server.getText().toString(),key.getText().toString(),labAvailable)
                ? "Destination saved securely on this phone." : "Could not save the destination. Streaming still works.");
        });
        forgetDestination.setOnClickListener(v -> {
            if (!canEditDestination() || !DestinationVault.eligible(mode())) return;
            final StreamPolicy.Mode selectedMode = mode();
            new AlertDialog.Builder(this).setTitle("Forget this destination?")
                .setMessage("Only the locally saved URL and key for this platform are removed. Your provider key is not reset.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Forget",(dialog,which) -> {
                    if (!canEditDestination() || mode() != selectedMode) return;
                    if (vault.forget(selectedMode)) {
                        server.setText(""); key.setText("");
                        put("Saved destination removed from this phone.");
                    } else put("Unable to forget the destination; retry when the phone is unlocked.");
                }).show();
        });
        quality = spinner(new String[]{"720p30 · 2.5 Mb/s","720p30 · 3.5 Mb/s","720p30 · 4.5 Mb/s"});
        quality.setSelection(1);
        options.addView(section("VIDEO QUALITY"));
        options.addView(quality);
        adaptive = new CheckBox(this);
        adaptive.setText("Adaptive bitrate (private lab experiment)");
        adaptive.setTextSize(13);
        adaptive.setTextColor(TEXT);
        adaptive.setMinimumHeight(dp(48));
        adaptive.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        options.addView(adaptive);
        overlay = spinner(new String[]{"Overlay off","PocketRoar corner mark","Custom corner graphic"});
        options.addView(section("GRAPHICS"));
        options.addView(overlay);
        pickOverlay = button("Choose graphic");
        addSpaced(options, pickOverlay, 4);
        pickOverlay.setOnClickListener(v -> {
            Intent file = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
            startActivityForResult(file, PICK_GRAPHIC);
        });
        pattern = new CheckBox(this);
        pattern.setText("Synthetic video (private lab only)");
        pattern.setTextSize(13);
        pattern.setTextColor(TEXT);
        pattern.setMinimumHeight(dp(48));
        pattern.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        pattern.setOnCheckedChangeListener((view, checked) -> controls());
        options.addView(pattern);
        reconnect = new CheckBox(this);
        reconnect.setText("Reconnect after uplink loss (muted synthetic lab only)");
        reconnect.setTextSize(13);
        reconnect.setTextColor(TEXT);
        reconnect.setMinimumHeight(dp(48));
        reconnect.setVisibility(View.GONE);
        reconnect.setOnCheckedChangeListener((view, checked) -> {
            if (!checked && labReconnect != null) {
                if (state == State.RECONNECTING || labReconnect.recovering()) {
                    reset("Private reconnect canceled. Stream stopped.");
                    return;
                }
                clearReconnect();
                if (engine != null) engine.getStreamClient().setReTries(0);
            }
            controls();
        });
        options.addView(reconnect);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.START);
        connect = studio.button("Connect source", StudioUi.Action.PRIMARY);
        go = studio.button("Go live", StudioUi.Action.PRIMARY);
        stop = studio.button("Stop", StudioUi.Action.STOP);
        addAction(row, connect, 1.35f, 0);
        addAction(row, go, 1, 7);
        addAction(row, stop, .83f, 7);
        addSpaced(monitor, row, 6);
        checkUsb = button("Check USB connection");
        addSpaced(options, checkUsb, 4);
        checkUsb.setOnClickListener(v -> put(UsbCameraSource.inspect(this)));
        Button sessionSummary = button("Session diagnostics");
        addSpaced(options, sessionSummary, 4);
        sessionSummary.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("Session diagnostics · local only")
            .setMessage(sessionDiagnostics == null
                ? "Start a broadcast to collect a session summary. Nothing is uploaded or saved."
                : sessionDiagnostics.describe(android.os.SystemClock.elapsedRealtime())
                    + "\n\nKept in this Studio screen only. Nothing is uploaded or saved.")
            .setPositiveButton("Close", null)
            .show());

        connect.setOnClickListener(v -> {
            pendingLabStart = false;
            if (missingPermission()) {
                pendingStart = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO}, PERMS);
            } else prepare();
        });
        go.setOnClickListener(v -> requestStart());
        stop.setOnClickListener(v -> reset("Stopped. No automatic restart."));

        preview.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {}
            @Override public void surfaceChanged(SurfaceHolder h,int fmt,int w,int height) {}
            @Override public void surfaceDestroyed(SurfaceHolder h) {
                if (engine != null) reset("Preview surface closed. Stream stopped.");
            }
        });
        destination.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id) {
                if (creatorSetup == null || !canEditDestination()) return;
                platformNote.setText(switch(mode()) {
                    case KICK -> getString(R.string.kick_draft_platform_note);
                    case TIKTOK -> "Experimental: eligible LIVE Center external encoder only. Set title, topic and cover there; secure URL required.";
                    case LAB -> "Debug-only receiver on your trusted Wi-Fi network.";
                    default -> "Specify an authorized secure RTMPS destination.";
                });
                creatorSetup.setVisibility(mode() == StreamPolicy.Mode.KICK || mode() == StreamPolicy.Mode.TIKTOK ? View.VISIBLE : View.GONE);
                kickDraft.setVisibility(mode() == StreamPolicy.Mode.KICK ? View.VISIBLE : View.GONE);
                // A destination switch must not carry a previous platform's credentials.
                if (DestinationVault.eligible(mode()))
                    getSharedPreferences("wired-ui",MODE_PRIVATE).edit().putString("platform",mode().name()).apply();
                DestinationVault.Destination savedDestination = vault.load(mode(),labAvailable);
                LabDefaults defaults = mode() == StreamPolicy.Mode.LAB
                    ? LabDefaults.validated(labAvailable,BuildConfig.WIRED_LAB_SERVER,BuildConfig.WIRED_LAB_KEY) : null;
                server.setText(defaults != null ? defaults.server() : savedDestination == null ? "" : savedDestination.server());
                key.setText(defaults != null ? defaults.key() : savedDestination == null ? "" : savedDestination.key());
                quickLab.setVisibility(labAvailable && mode() == StreamPolicy.Mode.LAB ? View.VISIBLE : View.GONE);
                if (mode() != StreamPolicy.Mode.LAB) pendingLabStart = false;
                saveDestination.setVisibility(DestinationVault.eligible(mode()) ? View.VISIBLE : View.GONE);
                forgetDestination.setVisibility(DestinationVault.eligible(mode()) ? View.VISIBLE : View.GONE);
                if (engine != null && (state == State.PREVIEW || state == State.READY)) updatePreviewStats();
                updateDeviceStatus();
                controls();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        setContentView(root);
        put("Connect one camera in USB Streaming (Sony) or Webcam mode (DJI), then tap Connect source.");
        controls();
    }

    private int dp(float size) { return studio.dp(size); }

    private void addSpaced(LinearLayout parent, View view, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(gap);
        parent.addView(view, params);
    }

    private void addAction(LinearLayout row, Button button, float weight, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, weight);
        params.setMarginStart(dp(gap));
        row.addView(button, params);
    }

    private void addCredential(LinearLayout parent, String label, EditText input) {
        TextView text = studio.text(label, 12, SECONDARY);
        text.setLabelFor(input.getId());
        addSpaced(parent, text, 9);
        addSpaced(parent, input, 4);
    }

    private TextView section(String value) {
        TextView label = studio.text(value, 11, SECONDARY);
        studio.heading(label);
        label.setLetterSpacing(.10f);
        label.setPadding(0, dp(12), 0, dp(5));
        return label;
    }

    private Spinner spinner(String[] items) { return studio.spinner(items); }
    private Button button(String text) { return studio.button(text, StudioUi.Action.SECONDARY); }
    private EditText field(String hint, int kind) {
        EditText e = new EditText(this);
        e.setId(View.generateViewId());
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setHint(hint);
        e.setInputType(kind);
        e.setSaveEnabled(false);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        studio.field(e);
        return e;
    }

    private boolean missingPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED;
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code == PERMS && pendingStart) {
            pendingStart = false;
            if (!missingPermission()) prepare();
            else { pendingLabStart = false; put("Camera and microphone permission are required."); }
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code,result,data);
        if (code != PICK_GRAPHIC || result != RESULT_OK || data == null || data.getData() == null || engine != null) return;
        Uri uri = data.getData();
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, bounds); }
            if (bounds.outWidth < 1 || bounds.outHeight < 1 || bounds.outWidth > 8192 || bounds.outHeight > 8192)
                throw new IllegalArgumentException();
            BitmapFactory.Options decode = new BitmapFactory.Options();
            decode.inSampleSize = 1;
            while (Math.max(bounds.outWidth,bounds.outHeight) / decode.inSampleSize > 512) decode.inSampleSize *= 2;
            try (InputStream in = getContentResolver().openInputStream(uri)) { chosenImage = BitmapFactory.decodeStream(in,null,decode); }
            if (chosenImage == null) throw new IllegalArgumentException();
            overlay.setSelection(2);
            put("Corner graphic ready. It stays on this phone.");
        } catch (Exception ignored) { put("Could not open that graphic. Choose an image up to 8192 pixels per side."); }
    }

    private Bitmap brandMark() {
        Bitmap b = Bitmap.createBitmap(288,74,Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.argb(225,16,23,28));
        c.drawRoundRect(0,0,288,74,16,16,p);
        p.setColor(Color.rgb(94,242,186));
        c.drawCircle(30,37,8,p);
        p.setTextSize(27);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        c.drawText("POCKETROAR", 53, 47, p);
        return b;
    }

    private StreamPolicy.Mode mode() {
        return switch(destination.getSelectedItemPosition()) {
            case 1 -> StreamPolicy.Mode.CUSTOM;
            case 2 -> StreamPolicy.Mode.LAB;
            case 3 -> StreamPolicy.Mode.TIKTOK;
            default -> StreamPolicy.Mode.KICK;
        };
    }

    private void put(String message) {
        if (!message.contentEquals(headline.getText())) {
            headline.setText(message);
            headline.setContentDescription(message);
        }
    }

    private void renderMonitorBadge() {
        switch (state) {
            case IDLE -> studio.pill(monitorBadge, "STANDBY", SECONDARY, CONTROL);
            case PREVIEW -> studio.pill(monitorBadge, "PREPARING", AMBER, AMBER_SHADE);
            case READY -> studio.pill(monitorBadge, "PREVIEW", MINT, MINT_SHADE);
            case CONNECTING -> studio.pill(monitorBadge, "CONNECTING", AMBER, AMBER_SHADE);
            case RECONNECTING -> studio.pill(monitorBadge, "RECONNECTING", AMBER, AMBER_SHADE);
            case PUBLISHING -> {
                if (everSent) studio.pill(monitorBadge, mode() == StreamPolicy.Mode.LAB ? "LAB FEED" : "SENDING", MINT, MINT_SHADE);
                else studio.pill(monitorBadge, "INGEST READY", AMBER, AMBER_SHADE);
            }
            case STOPPED -> studio.pill(monitorBadge, "STOPPED", SECONDARY, CONTROL);
        }
    }
    private boolean canEditDestination() {
        return state != State.CONNECTING && state != State.PUBLISHING && state != State.RECONNECTING;
    }
    private void updatePreviewStats() {
        stats.setText(activeSynthetic && mode() != StreamPolicy.Mode.LAB
            ? "Synthetic preview: select Private Wi-Fi lab to publish."
            : "Preview only. Nothing is being sent.");
        stats.setContentDescription(stats.getText());
    }
    private void controls() {
        renderMonitorBadge();
        boolean idle = engine == null;
        connect.setEnabled(idle);
        checkUsb.setEnabled(idle);
        creatorSetup.setEnabled(idle);
        kickDraft.setEnabled(idle);
        boolean editable = canEditDestination();
        saveDestination.setEnabled(editable);
        forgetDestination.setEnabled(editable);
        go.setEnabled(state == State.READY && (!activeSynthetic || mode() == StreamPolicy.Mode.LAB));
        quickLab.setEnabled(labAvailable && mode() == StreamPolicy.Mode.LAB && (idle || state == State.READY));
        stop.setEnabled(!idle);
        quality.setEnabled(idle);
        adaptive.setEnabled(idle);
        overlay.setEnabled(idle);
        pickOverlay.setEnabled(idle);
        destination.setEnabled(editable);
        pattern.setEnabled(idle);
        boolean reconnectVisible = labAvailable && mode() == StreamPolicy.Mode.LAB && pattern.isChecked();
        reconnect.setVisibility(reconnectVisible ? View.VISIBLE : View.GONE);
        reconnect.setEnabled(reconnectVisible && (idle || state == State.READY || labReconnect != null));
        server.setEnabled(editable);
        key.setEnabled(editable);
    }

    private void quickStartLab() {
        if (!labAvailable || mode() != StreamPolicy.Mode.LAB || (engine != null && state != State.READY)) return;
        try { StreamPolicy.endpoint(StreamPolicy.Mode.LAB,server.getText().toString(),key.getText().toString(),labAvailable); }
        catch (IllegalArgumentException e) { put(e.getMessage()); return; }
        if (state == State.READY) { requestStart(); return; }
        if (!preview.getHolder().getSurface().isValid()) { put("Wait for the preview to appear, then retry private test."); return; }
        pendingLabStart = true;
        if (missingPermission()) {
            pendingStart = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO},PERMS);
        } else prepare();
    }

    private void prepare() {
        if (engine != null || !preview.getHolder().getSurface().isValid()) { pendingLabStart = false; return; }
        final boolean synthetic = labAvailable && pattern.isChecked();
        if (synthetic && mode() != StreamPolicy.Mode.LAB) {
            pendingLabStart = false; put("Select Private Wi-Fi lab to use synthetic video."); return;
        }
        int overlayMode = overlay.getSelectedItemPosition();
        if (overlayMode == 2 && chosenImage == null) {
            pendingLabStart = false; put("Choose a custom graphic or select Overlay off."); return;
        }
        final int g = ++generation;
        activeSynthetic = synthetic;
        try {
            VideoSource source = synthetic ? new PatternSource(() -> ui.post(() -> ready(g, "Synthetic source ready (lab only).")))
                : new UsbCameraSource(getApplicationContext(), ui, new UsbCameraSource.Observer() {
                    @Override public void waiting(String message) { if (generation == g) put(message); }
                    @Override public void ready(String message) { MainActivity.this.ready(g, message); }
                    @Override public void lost(String message) { if (generation == g) reset(message + " Connect again to restart."); }
                });
            MicrophoneSource audio = new MicrophoneSource();
            // Do not transmit microphone audio in a synthetic lab benchmark.
            if (synthetic) audio.mute();
            RtmpStream s = new RtmpStream(getApplicationContext(), checker(g), source, audio);
            engine = s;
            s.setVideoCodec(VideoCodec.H264);
            s.getStreamClient().setLogs(false);
            s.getStreamClient().setTlsHostVerification(true); // RTMPS must verify certificate hostname.
            s.getStreamClient().setReTries(0);
            int b = StreamPolicy.bitrate(quality.getSelectedItemPosition());
            configuredBitrate = b;
            if (!s.prepareVideo(StreamPolicy.WIDTH,StreamPolicy.HEIGHT,b,StreamPolicy.FPS,StreamPolicy.KEYFRAME_SECONDS,0)
                || !s.prepareAudio(StreamPolicy.MIC_HZ,true,StreamPolicy.MIC_BITS)) {
                reset("This device did not accept the 720p30 video or 48 kHz stereo audio settings."); return;
            }
            state = State.PREVIEW;
            put(synthetic ? "Starting private lab pattern…" : "Waiting for a real USB camera frame…");
            s.startPreview(preview,false);
            if (overlayMode != 0) {
                Bitmap graphic = overlayMode == 1 ? brandMark() : chosenImage.copy(Bitmap.Config.ARGB_8888, false);
                ImageFilterRender filter = new ImageFilterRender();
                float ratio = (float) graphic.getWidth() / graphic.getHeight();
                float w = Math.min(21f, 20f * ratio * 9f / 16f);
                float h = Math.min(20f, w * (16f / 9f) / ratio);
                filter.setImage(graphic);
                filter.setScale(w,h);
                filter.setPosition(100f-w-3f,3f);
                s.getGlInterface().setFilter(filter);
            }
            updatePreviewStats();
            controls();
            ui.postDelayed(() -> {
                if (generation == g && state == State.PREVIEW)
                    reset(source instanceof UsbCameraSource usb ? usb.timeoutMessage() : "No usable test frame arrived.");
            }, 20_000);
        } catch (RuntimeException ignored) {
            reset("Could not start the preview or the encoder.");
        }
    }

    private void ready(int g,String message) {
        if (g != generation || state != State.PREVIEW) return;
        state = State.READY;
        put(message);
        controls();
        boolean startLab = pendingLabStart;
        pendingLabStart = false;
        if (startLab && labAvailable && mode() == StreamPolicy.Mode.LAB) requestStart();
    }
    private void requestStart() {
        if (state != State.READY || engine == null) return;
        final StreamPolicy.Mode m = mode();
        if (activeSynthetic && m != StreamPolicy.Mode.LAB) {
            put("Synthetic video may only be sent to the Private Wi-Fi lab."); return;
        }
        final String selectedServer = server.getText().toString();
        final String selectedKey = key.getText().toString();
        final String path;
        try { path = StreamPolicy.endpoint(m, selectedServer,selectedKey,labAvailable); }
        catch (IllegalArgumentException error) { put(error.getMessage()); return; }
        final int g = generation;
        if (m == StreamPolicy.Mode.LAB) {
            if (activeSynthetic && reconnect.isChecked() && !path.startsWith("rtmp://")) {
                put("Synthetic reconnect needs private RTMP. Turn reconnect off to use RTMPS.");
                return;
            }
            launch(g, path);
            return;
        }
        new AlertDialog.Builder(this).setTitle(m == StreamPolicy.Mode.TIKTOK ? "Start experimental TikTok LIVE?" : "Start broadcasting?")
            .setMessage(m == StreamPolicy.Mode.TIKTOK ? "Only continue if the official LIVE Center grants your account external encoder access. This sends landscape video and microphone audio to your channel; TikTok may make it public immediately. Metadata and portrait quality are not yet verified." : "This sends live video and microphone audio to the selected platform. Your channel may go public immediately.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Start broadcast",(dialog,which) -> {
                if (g != generation || state != State.READY || mode() != m
                    || activeSynthetic || !selectedServer.equals(server.getText().toString())
                    || !selectedKey.equals(key.getText().toString())) return;
                // The explicit start also opts into the owner's requested local destination recall.
                vault.save(m,selectedServer,selectedKey,labAvailable);
                launch(g,path);
            }).show();
    }
    private void launch(int g,String path) {
        if (g != generation || engine == null || state != State.READY) return;
        state = State.CONNECTING;
        everSent = false;
        reportedBitrate = 0;
        queueBytes = 0;
        requestedBitrate = configuredBitrate;
        requestedFps = StreamPolicy.FPS;
        sessionDiagnostics = new SessionDiagnostics(android.os.SystemClock.elapsedRealtime(), requestedBitrate, requestedFps);
        sessionDiagnostics.device(lastDeviceSnapshot);
        controller = labAvailable && mode() == StreamPolicy.Mode.LAB && adaptive.isChecked()
            ? new AdaptiveVideoBitrate(configuredBitrate) : null;
        framePressure = controller == null ? null : new AdaptiveFramePressure();
        labReconnect = LabReconnect.create(labAvailable, mode(), activeSynthetic,
            reconnect.isChecked() && engine.getVideoSource() instanceof PatternSource
                && engine.getAudioSource() instanceof MicrophoneSource mic && mic.isMuted(), path);
        if (labReconnect != null) {
            if (!canReconnect(g, labReconnect)) {
                reset("Private reconnect is not authorized in this session.");
                return;
            }
            engine.getStreamClient().setReTries(LabReconnect.MAX_ATTEMPTS);
        }
        put("Connecting. Not live yet.");
        controls();
        try { engine.startStream(path); } catch (RuntimeException ignored) { reset("Could not start the stream."); return;}
        ui.postDelayed(() -> {
            if (generation == g && state == State.CONNECTING) reset("No ingest confirmation. Stream stopped.");
        }, 12_000);
    }

    private ConnectChecker checker(int g) {
        return new ConnectChecker() {
            @Override public void onConnectionStarted(String endpoint) {
                ui.post(() -> {
                    LabReconnect lease = labReconnect;
                    if (g != generation || lease == null) return;
                    if (!canReconnect(g, lease)
                        || !lease.transportStarted(endpoint, android.os.SystemClock.elapsedRealtime()))
                        reset("Private reconnect authorization changed. Stream stopped.");
                });
            }
            @Override public void onConnectionSuccess() {
                ui.post(() -> {
                    if (g != generation || (state != State.CONNECTING && state != State.RECONNECTING)) return;
                    LabReconnect lease = labReconnect;
                    boolean retried = state == State.RECONNECTING;
                    if (lease != null && (!canReconnect(g, lease)
                        || !lease.accepted(android.os.SystemClock.elapsedRealtime()))) {
                        reset("Private ingest acknowledgement was out of sequence. Stream stopped.");
                        return;
                    }
                    // The pinned sender resets all packet counters during transport teardown.
                    // A confirmed replacement transport starts from zero inside this same summary.
                    if (retried && sessionDiagnostics != null) sessionDiagnostics.transportRestarted();
                    state = State.PUBLISHING;
                    everSent = false;
                    // The encoder may have started before RTMP publish acceptance. Ask for
                    // a fresh IDR now instead of waiting for the next two-second GOP.
                    try { engine.requestKeyframe(); } catch (RuntimeException ignored) {
                        // Some hardware encoders ignore explicit requests; the fixed GOP
                        // and existing bounded video watchdog remain the fallback.
                    }
                    lastVideoPackets = 0;
                    lastVideoAt = android.os.SystemClock.elapsedRealtime();
                    put(retried ? "Private ingest reconnected. Waiting for new video packets."
                        : "Ingest connected. Waiting for video packets.");
                    controls();
                    readMetrics(g, ++mediaEpoch);
                });
            }
            @Override public void onConnectionFailed(String reason) {
                ui.post(() -> handleIngestFailure(g, reason));
            }
            @Override public void onNewBitrate(long bitrate) {
                ui.post(() -> {
                    if (g != generation || state == State.RECONNECTING
                            || (labReconnect != null && labReconnect.recovering() && !everSent)) return;
                    reportedBitrate = bitrate;
                    if (sessionDiagnostics != null) sessionDiagnostics.throughput(bitrate);
                });
            }
            @Override public void onStreamingStats(StreamingStatsReport report) {
                ui.post(() -> {
                    if (g != generation || state != State.PUBLISHING || engine == null) return;
                    queueBytes = report.getQueueBytesOut();
                    boolean awaitingReconnectMedia = labReconnect != null && labReconnect.recovering() && !everSent;
                    if (!awaitingReconnectMedia && sessionDiagnostics != null) sessionDiagnostics.queue(queueBytes);
                    if (controller == null || awaitingReconnectMedia) return;
                    int next = controller.update(report);
                    try {
                        // The codec method has no positive acknowledgement; report this as a requested target.
                        if (next != requestedBitrate) {
                            engine.setVideoBitrateOnFly(next);
                            requestedBitrate = next;
                        }
                        if (framePressure != null) {
                            var c = engine.getStreamClient();
                            int cadence = framePressure.update(queueBytes,requestedBitrate,c.getDroppedVideoFrames(),c.getDroppedAudioFrames());
                            if (cadence != requestedFps) {
                                engine.getGlInterface().forceFpsLimit(cadence);
                                requestedFps = cadence;
                            }
                        }
                    } catch (RuntimeException ignored) {
                        controller = null;
                        framePressure = null;
                        put("Bitrate adaptation unavailable on this encoder; continuing at last setting.");
                    } finally {
                        if (sessionDiagnostics != null) sessionDiagnostics.request(requestedBitrate, requestedFps);
                    }
                });
            }
            @Override public void onDisconnect() {
                ui.post(() -> { if (g == generation) reset("Ingest disconnected. No automatic restart."); });
            }
            @Override public void onAuthError() {
                ui.post(() -> { if (g == generation) reset("Ingest rejected access. Check the server URL and stream key."); });
            }
            @Override public void onAuthSuccess() {}
        };
    }

    private void readMetrics(int g, int epoch) {
        if (g != generation || epoch != mediaEpoch || state != State.PUBLISHING || engine == null) return;
        var client = engine.getStreamClient();
        long sent = client.getSentVideoFrames();
        long dropped = client.getDroppedVideoFrames();
        if (sessionDiagnostics != null) sessionDiagnostics.packets(sent, client.getSentAudioFrames(),
            dropped, client.getDroppedAudioFrames());
        long now = android.os.SystemClock.elapsedRealtime();
        if (sent > lastVideoPackets) { lastVideoPackets = sent; lastVideoAt = now; }
        if (now - lastVideoAt > 7000) { reset("No video packets for seven seconds. Stream stopped safely."); return; }
        if (sent > 0 && !everSent) {
            if (labReconnect != null) {
                if (!labReconnect.mediaSent(now)) {
                    reset("Private reconnect expired before fresh video. Stream stopped.");
                    return;
                }
                if (retryDeadline != null) ui.removeCallbacks(retryDeadline);
                retryDeadline = null;
            }
            everSent = true;
            renderMonitorBadge();
            put(mode() == StreamPolicy.Mode.LAB ? "Publishing to private lab." : "Video sent to ingest. Check the platform for public playback.");
        }
        stats.setText((reportedBitrate / 1000) + " kb/s up  ·  " + sent + " sent  ·  "
            + dropped + " dropped\nTarget: " + (requestedBitrate / 1000)
            + " kb/s  ·  Queue: " + (queueBytes / 1024) + " KiB  ·  FPS cap: " + requestedFps);
        stats.setContentDescription(stats.getText());
        ui.postDelayed(() -> readMetrics(g, epoch),1000);
    }
    private boolean canReconnect(int g, LabReconnect lease) {
        if (g != generation || labReconnect != lease || engine == null || !foreground
                || isDestroyed() || isFinishing() || !labAvailable || mode() != StreamPolicy.Mode.LAB
                || !preview.getHolder().getSurface().isValid() || missingPermission()
                || !reconnect.isChecked() || !activeSynthetic
                || !(engine.getVideoSource() instanceof PatternSource)
                || !(engine.getAudioSource() instanceof MicrophoneSource mic) || !mic.isMuted()) return false;
        try {
            return lease.matches(StreamPolicy.endpoint(StreamPolicy.Mode.LAB,
                server.getText().toString(), key.getText().toString(), labAvailable));
        } catch (IllegalArgumentException ignored) { return false; }
    }

    private void handleIngestFailure(int g, String reason) {
        if (g != generation || engine == null) return;
        LabReconnect lease = labReconnect;
        if (lease == null || !canReconnect(g, lease)) {
            reset("Ingest connection failed or dropped. No automatic restart.");
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        switch (lease.failed(reason, now)) {
            case IGNORE -> { return; }
            case STOP -> { reset("Private ingest connection failed. No further reconnect."); return; }
            case WAIT -> { }
        }
        LabReconnect.Plan plan = lease.plan();
        sampleLastTransport(); // Capture the current epoch before the retry resets SDK counters.
        state = State.RECONNECTING;
        ++mediaEpoch;
        reportedBitrate = queueBytes = 0;
        stats.setText("");
        stats.setContentDescription(null);
        put("Private link lost. Retry " + plan.attempt() + " of " + LabReconnect.MAX_ATTEMPTS + " pending.");
        controls();
        if (retryDeadline != null) ui.removeCallbacks(retryDeadline);
        retryDeadline = () -> {
            if (g == generation && labReconnect == lease && lease.expired(android.os.SystemClock.elapsedRealtime()))
                reset("Private reconnect window expired. Stream stopped.");
        };
        ui.postDelayed(retryDeadline, Math.max(0, lease.expiresMs() - now));
        retryDue = () -> {
            retryDue = null;
            if (g != generation || labReconnect != lease || state != State.RECONNECTING) return;
            if (!canReconnect(g, lease) || !lease.begin(plan, android.os.SystemClock.elapsedRealtime())) {
                reset("Private reconnect interrupted. Stream stopped.");
                return;
            }
            try {
                // Backoff belongs to the Activity, not to RootEncoder's delayed retry job.
                // This retries only the RTMP transport. It does not call startStream again.
                if (!engine.getStreamClient().reTry(0, reason, lease.endpoint()))
                    reset("Private ingest rejected the retry. Stream stopped.");
            } catch (RuntimeException ignored) { reset("Private ingest could not reconnect. Stream stopped."); }
        };
        ui.postDelayed(retryDue, Math.max(0, plan.dueMs() - now));
    }

    private void clearReconnect() {
        if (retryDue != null) ui.removeCallbacks(retryDue);
        if (retryDeadline != null) ui.removeCallbacks(retryDeadline);
        retryDue = retryDeadline = null;
        if (labReconnect != null) labReconnect.close();
        labReconnect = null;
    }

    private void sampleLastTransport() {
        // During backoff or the connect handshake the native counters may already be reset.
        if (engine == null || state != State.PUBLISHING || sessionDiagnostics == null) return;
        var client = engine.getStreamClient();
        sessionDiagnostics.packets(client.getSentVideoFrames(), client.getSentAudioFrames(),
            client.getDroppedVideoFrames(), client.getDroppedAudioFrames());
    }

    private void reset(String message) {
        ++generation; // Late callbacks cannot revive a previous stream.
        ++mediaEpoch;
        if (sessionDiagnostics != null) {
            sampleLastTransport();
            sessionDiagnostics.finish(android.os.SystemClock.elapsedRealtime());
        }
        clearReconnect();
        RtmpStream old = engine;
        engine = null;
        controller = null;
        framePressure = null;
        state = State.STOPPED;
        activeSynthetic = false;
        pendingLabStart = false;
        pendingStart = false;
        if (old != null) {
            try { if (old.isStreaming()) old.stopStream(); } catch (RuntimeException ignored) {}
            try { old.release(); } catch (RuntimeException ignored) {}
        }
        stats.setText("");
        stats.setContentDescription(null);
        put(message);
        controls();
    }
    private void updateDeviceStatus() {
        if (lastDeviceSnapshot == null) return;
        DeviceReadiness.Alert alert = DeviceReadiness.alert(lastDeviceSnapshot, mode() == StreamPolicy.Mode.LAB);
        int warning = switch (alert) {
            case CRITICAL_HEAT -> R.string.device_warn_critical_heat;
            case NO_NETWORK -> R.string.device_warn_no_network;
            case HOT_PHONE -> R.string.device_warn_hot;
            case LOW_BATTERY -> R.string.device_warn_battery;
            case UNVERIFIED_INTERNET -> R.string.device_warn_unverified;
            case BATTERY_SAVER -> R.string.device_warn_saver;
            case NONE -> 0;
        };
        String summary = describeDevice(lastDeviceSnapshot);
        String message = warning == 0 ? summary : getString(R.string.device_warning_status, getString(warning), summary);
        if (!message.contentEquals(deviceStatus.getText())) {
            deviceStatus.setText(message);
            deviceStatus.setContentDescription(message);
            deviceStatus.setTextColor(alert == DeviceReadiness.Alert.NONE ? SECONDARY : AMBER);
        }
    }

    private String describeDevice(DeviceReadiness.Snapshot snapshot) {
        int link = switch (snapshot.link()) {
            case UNKNOWN -> R.string.device_network_unknown;
            case OFFLINE -> R.string.device_network_offline;
            case WIFI -> R.string.device_network_wifi;
            case MOBILE -> R.string.device_network_mobile;
            case WIRED -> R.string.device_network_wired;
            case VPN -> R.string.device_network_vpn;
            case OTHER -> R.string.device_network_other;
        };
        int heat = switch (snapshot.heat()) {
            case UNKNOWN -> R.string.device_heat_unknown;
            case NORMAL -> R.string.device_heat_normal;
            case WARM -> R.string.device_heat_warm;
            case HOT -> R.string.device_heat_hot;
            case CRITICAL -> R.string.device_heat_critical;
        };
        String battery = snapshot.battery() >= 0 ? getString(R.string.device_battery, snapshot.battery())
            : getString(R.string.device_battery_unknown);
        if (snapshot.charging() == DeviceReadiness.Charging.EXTERNAL_POWER) {
            battery = getString(R.string.device_external_power, battery);
        }
        return getString(R.string.device_status, getString(link), battery, getString(heat));
    }

    @Override protected void onStart() {
        super.onStart();
        ui.removeCallbacks(pollDeviceStatus);
        pollDeviceStatus.run();
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
    }

    @Override protected void onPause() {
        foreground = false;
        if (labReconnect != null) reset("Private lab left the foreground. Stream stopped.");
        super.onPause();
    }

    @Override protected void onStop() {
        foreground = false;
        ui.removeCallbacks(pollDeviceStatus);
        pendingLabStart = false;
        if (engine != null) reset("App left the foreground. Stream stopped.");
        super.onStop();
    }
}
