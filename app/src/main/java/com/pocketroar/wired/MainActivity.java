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
import com.pedro.encoder.input.audio.CustomAudioEffect;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.video.VideoSource;
import com.pedro.library.rtmp.RtmpStream;
import com.pedro.encoder.input.gl.render.filters.object.ImageFilterRender;
import static com.pocketroar.wired.StudioColors.*;

public final class MainActivity extends Activity {
    private enum State { IDLE, PREVIEW, READY, CONNECTING, PUBLISHING, STOPPED }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private State state = State.IDLE;
    private int generation = 0;
    private boolean labAvailable;
    private RtmpStream engine;
    private TextView headline, stats, deviceStatus, monitorBadge;
    private StudioUi studio;
    private DeviceStatusReader deviceStatusReader;
    private DeviceReadiness.Snapshot lastDeviceSnapshot;
    private final Runnable pollDeviceStatus = new Runnable() {
        @Override public void run() {
            lastDeviceSnapshot = deviceStatusReader.read();
            updateDeviceStatus();
            ui.postDelayed(this, 5_000L);
        }
    };
    private SurfaceView preview;
    private Button connect, go, stop, pickOverlay, checkUsb, creatorSetup, saveDestination, forgetDestination, switchCamera, quickLab;
    private DestinationVault vault;
    private TextView platformNote;
    private Spinner overlay;
    private Bitmap chosenImage;
    private EditText server, key;
    private Spinner destination, quality, recoveryTimeout;
    private CheckBox pattern, adaptive, holdOnCameraLoss;
    private AdaptiveVideoBitrate controller;
    private AdaptiveFramePressure framePressure;
    private int requestedFps;
    private int configuredBitrate, requestedBitrate;
    private long queueBytes;
    private boolean pendingStart, pendingLabStart, everSent, activeSynthetic, recoveryArmed, manualSwitch, sawDetach;
    private int cameraEpoch;
    private CameraRecovery.Identity cameraIdentity;
    private StableCameraCompositor privateCameraBridge;
    private LabRecoveryAudioGate privateAudioGate;
    private long privatePreviewDeadline;
    private boolean privateCameraVisible, privateManualCandidateRequested;
    private static final long PRIVATE_CAMERA_POLL_MS = 500;
    private static final long PRIVATE_INPUT_TIMEOUT_MS = 8_000;
    private static final long PREVIEW_TIMEOUT_MS = 20_000;
    private long recoveryDeadline, nextRecoveryAttempt, recoveryHoldMs;
    private long reportedBitrate;
    private static final int PERMS = 72;
    private static final int PICK_GRAPHIC = 73;
    private static final int PICK_RECOVERY_GRAPHIC = 74;
    private static final java.util.concurrent.ExecutorService SLATE_IO =
        java.util.concurrent.Executors.newSingleThreadExecutor();
    private Button pickRecoveryGraphic, clearRecoveryGraphic, resumeRecoveryMic;
    private LocalRecoverySlate localSlate;
    private Bitmap recoveryGraphic;
    private boolean slateBusy;
    private int slateRequest;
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
        pickOverlay.setOnClickListener(v -> openGraphicPicker(PICK_GRAPHIC));
        pattern = new CheckBox(this);
        pattern.setText("Synthetic video (private lab only)");
        pattern.setTextSize(13);
        pattern.setTextColor(TEXT);
        pattern.setMinimumHeight(dp(48));
        pattern.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        pattern.setOnCheckedChangeListener((view, checked) -> controls());
        options.addView(pattern);
        holdOnCameraLoss = new CheckBox(this);
        holdOnCameraLoss.setChecked(false);
        holdOnCameraLoss.setText("Keep stream open during camera loss or swap (private lab only)");
        holdOnCameraLoss.setTextSize(13);
        holdOnCameraLoss.setTextColor(TEXT);
        holdOnCameraLoss.setMinimumHeight(dp(48));
        holdOnCameraLoss.setOnCheckedChangeListener((view, checked) -> controls());
        holdOnCameraLoss.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        options.addView(holdOnCameraLoss);
        pickRecoveryGraphic = button(getString(R.string.private_slate_choose));
        clearRecoveryGraphic = button(getString(R.string.private_slate_clear));
        addSpaced(options, pickRecoveryGraphic, 4);
        addSpaced(options, clearRecoveryGraphic, 4);
        pickRecoveryGraphic.setOnClickListener(v -> {
            if (canEditRecoveryGraphic()) openGraphicPicker(PICK_RECOVERY_GRAPHIC);
        });
        clearRecoveryGraphic.setOnClickListener(v -> {
            if (canEditRecoveryGraphic()) updateStoredSlate(null);
        });
        if (labAvailable) localSlate = new LocalRecoverySlate(this);
        recoveryTimeout = spinner(new String[]{"Reconnect timeout · 1 min","Reconnect timeout · 5 min","Reconnect timeout · 20 min"});
        recoveryTimeout.setSelection(CameraRecovery.DEFAULT_TIMEOUT_PRESET);
        recoveryTimeout.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        options.addView(recoveryTimeout);
        switchCamera = button("Switch camera");
        switchCamera.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        addSpaced(options, switchCamera, 4);
        switchCamera.setOnClickListener(v -> requestCameraSwitch());
        resumeRecoveryMic = button(getString(R.string.private_slate_resume_mic));
        addSpaced(options, resumeRecoveryMic, 4);
        resumeRecoveryMic.setOnClickListener(v -> {
            if (!canResumeRecoveryMic()) return;
            if (engine.getAudioSource() instanceof MicrophoneSource mic) {
                if (privateAudioGate == null || !privateAudioGate.resume()) return;
                mic.unMute();
                put(getString(R.string.private_slate_mic_resumed));
                controls();
            }
        });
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
                    case KICK -> "Verified video path. Set stream title, category and audience in Kick until account linking is enabled.";
                    case TIKTOK -> "Experimental: eligible LIVE Center external encoder only. Set title, topic and cover there; secure URL required.";
                    case LAB -> "Debug-only receiver on your trusted Wi-Fi network.";
                    default -> "Specify an authorized secure RTMPS destination.";
                });
                creatorSetup.setVisibility(mode() == StreamPolicy.Mode.KICK || mode() == StreamPolicy.Mode.TIKTOK ? View.VISIBLE : View.GONE);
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
        if (localSlate != null) {
            slateBusy = true;
            controls();
            int request = slateRequest;
            LocalRecoverySlate store = localSlate;
            SLATE_IO.execute(() -> {
                Bitmap savedSlate = store.load();
                ui.post(() -> {
                    if (request != slateRequest || isDestroyed() || isFinishing()) return;
                    slateBusy = false;
                    recoveryGraphic = savedSlate;
                    controls();
                });
            });
        }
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

    private void openGraphicPicker(int request) {
        Intent file = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        if (request == PICK_RECOVERY_GRAPHIC) {
            file.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/jpeg", "image/png"});
        }
        try { startActivityForResult(file, request); }
        catch (android.content.ActivityNotFoundException ignored) { put(getString(R.string.private_slate_no_picker)); }
    }

    private boolean canEditRecoveryGraphic() {
        return labAvailable && mode() == StreamPolicy.Mode.LAB && engine == null && !slateBusy;
    }

    private boolean canResumeRecoveryMic() {
        return labAvailable && recoveryArmed && mode() == StreamPolicy.Mode.LAB && privateCameraVisible
            && engine != null && state == State.PUBLISHING && privateAudioGate != null
            && privateAudioGate.canResume();
    }

    private void updateStoredSlate(Uri selected) {
        int request = ++slateRequest;
        LocalRecoverySlate store = localSlate;
        slateBusy = true;
        controls();
        SLATE_IO.execute(() -> {
            Bitmap result = null;
            boolean successful = false;
            try {
                if (selected == null) store.clear();
                else result = store.importGraphic(selected);
                successful = true;
            } catch (java.io.IOException | RuntimeException ignored) { }
            final Bitmap image = result;
            final boolean saved = successful;
            ui.post(() -> {
                if (request != slateRequest || isDestroyed() || isFinishing()) return;
                slateBusy = false;
                if (saved) recoveryGraphic = image;
                if (engine == null && mode() == StreamPolicy.Mode.LAB) put(getString(saved
                    ? (image == null ? R.string.private_slate_default : R.string.private_slate_saved)
                    : R.string.private_slate_rejected));
                controls();
            });
        });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code,result,data);
        if (code == PICK_RECOVERY_GRAPHIC) {
            if (result == RESULT_OK && data != null && data.getData() != null && canEditRecoveryGraphic())
                updateStoredSlate(data.getData());
            return;
        }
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
            case PUBLISHING -> {
                if (recoveryArmed && recoveryDeadline != 0)
                    studio.pill(monitorBadge, "RECOVERING", AMBER, AMBER_SHADE);
                else if (everSent) studio.pill(monitorBadge, mode() == StreamPolicy.Mode.LAB ? "LAB FEED" : "SENDING", MINT, MINT_SHADE);
                else studio.pill(monitorBadge, "INGEST READY", AMBER, AMBER_SHADE);
            }
            case STOPPED -> studio.pill(monitorBadge, "STOPPED", SECONDARY, CONTROL);
        }
    }
    private boolean canEditDestination() {
        return state != State.CONNECTING && state != State.PUBLISHING;
    }
    private void updatePreviewStats() {
        stats.setText(activeSynthetic && mode() != StreamPolicy.Mode.LAB
            ? "Synthetic preview: select Private Wi-Fi lab to publish."
            : "Preview only. Nothing is being sent.");
        stats.setContentDescription(stats.getText());
    }
    private boolean awaitsPrivateSlate() {
        return slateBusy && CameraRecovery.canArm(labAvailable, mode(), pattern.isChecked(), holdOnCameraLoss.isChecked());
    }

    private void controls() {
        renderMonitorBadge();
        boolean idle = engine == null;
        connect.setEnabled(idle && !awaitsPrivateSlate());
        checkUsb.setEnabled(idle);
        creatorSetup.setEnabled(idle);
        boolean editable = canEditDestination();
        saveDestination.setEnabled(editable);
        forgetDestination.setEnabled(editable);
        go.setEnabled(state == State.READY && (!activeSynthetic || mode() == StreamPolicy.Mode.LAB));
        quickLab.setEnabled(labAvailable && !awaitsPrivateSlate() && mode() == StreamPolicy.Mode.LAB && (idle || state == State.READY));
        stop.setEnabled(!idle);
        quality.setEnabled(idle);
        adaptive.setEnabled(idle);
        overlay.setEnabled(idle);
        pickOverlay.setEnabled(idle);
        destination.setEnabled(editable && privateCameraBridge == null);
        pattern.setEnabled(idle);
        holdOnCameraLoss.setEnabled(idle);
        recoveryTimeout.setEnabled(idle);
        boolean showSlate = labAvailable && mode() == StreamPolicy.Mode.LAB;
        holdOnCameraLoss.setVisibility(showSlate ? View.VISIBLE : View.GONE);
        recoveryTimeout.setVisibility(showSlate ? View.VISIBLE : View.GONE);
        switchCamera.setVisibility(recoveryArmed && state == State.PUBLISHING ? View.VISIBLE : View.GONE);
        pickRecoveryGraphic.setVisibility(showSlate ? View.VISIBLE : View.GONE);
        clearRecoveryGraphic.setVisibility(showSlate ? View.VISIBLE : View.GONE);
        pickRecoveryGraphic.setEnabled(canEditRecoveryGraphic());
        clearRecoveryGraphic.setEnabled(canEditRecoveryGraphic() && recoveryGraphic != null);
        resumeRecoveryMic.setVisibility(canResumeRecoveryMic() ? View.VISIBLE : View.GONE);
        switchCamera.setEnabled(CameraRecovery.canHold(recoveryArmed,state == State.PUBLISHING,activeSynthetic,cameraIdentity) && !manualSwitch);
        server.setEnabled(editable);
        key.setEnabled(editable);
    }

    private void quickStartLab() {
        if (awaitsPrivateSlate() || !labAvailable || mode() != StreamPolicy.Mode.LAB || (engine != null && state != State.READY)) return;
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
        if (awaitsPrivateSlate() || engine != null || !preview.getHolder().getSurface().isValid()) { pendingLabStart = false; return; }
        final boolean synthetic = labAvailable && pattern.isChecked();
        if (synthetic && mode() != StreamPolicy.Mode.LAB) {
            pendingLabStart = false; put("Select Private Wi-Fi lab to use synthetic video."); return;
        }
        int overlayMode = overlay.getSelectedItemPosition();
        if (overlayMode == 2 && chosenImage == null) {
            pendingLabStart = false; put("Choose a custom graphic or select Overlay off."); return;
        }
        final boolean usePrivateBridge = CameraRecovery.canArm(
            labAvailable, mode(), synthetic, holdOnCameraLoss.isChecked());
        if (usePrivateBridge && overlayMode != 0) {
            pendingLabStart = false;
            put("Turn the corner overlay off for the full-screen private recovery slate.");
            return;
        }
        final int g = ++generation;
        activeSynthetic = synthetic;
        recoveryArmed = false;
        cameraIdentity = null;
        recoveryHoldMs = CameraRecovery.holdMillis(recoveryTimeout.getSelectedItemPosition());
        manualSwitch = sawDetach = privateCameraVisible = privateManualCandidateRequested = false;
        recoveryDeadline = nextRecoveryAttempt = 0;
        try {
            MicrophoneSource audio = new MicrophoneSource();
            VideoSource source;
            if (usePrivateBridge) {
                LabRecoveryAudioGate gate = new LabRecoveryAudioGate();
                privateAudioGate = gate;
                audio.mute();
                audio.setAudioEffect(new CustomAudioEffect() {
                    @Override public byte[] process(byte[] pcm) { return gate.process(pcm); }
                });
                source = privateCameraBridge = createPrivateCameraBridge(g, gate);
            } else if (synthetic) {
                audio.mute();
                source = new PatternSource(() -> ui.post(() -> ready(g, "Synthetic source ready (lab only).")));
            } else {
                source = newCamera(g);
            }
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
            if (usePrivateBridge) {
                privatePreviewDeadline = android.os.SystemClock.elapsedRealtime() + PREVIEW_TIMEOUT_MS;
                ui.post(() -> pollPrivateCamera(g));
            }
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
            if (!usePrivateBridge) ui.postDelayed(() -> {
                if (generation == g && state == State.PREVIEW)
                    reset(source instanceof UsbCameraSource usb ? usb.timeoutMessage() : "No usable test frame arrived.");
            }, PREVIEW_TIMEOUT_MS);
        } catch (RuntimeException ignored) {
            reset("Could not start the preview or the encoder.");
        }
    }

    private UsbCameraSource newCamera(int g) {
        final int epoch = ++cameraEpoch;
        return new UsbCameraSource(getApplicationContext(), ui, new UsbCameraSource.Observer() {
            @Override public void waiting(String message) {
                ui.post(() -> {
                    if (generation == g && cameraEpoch == epoch) put(message);
                });
            }
            @Override public void ready(String message) {
                if (generation != g || cameraEpoch != epoch || engine == null) return;
                MainActivity.this.ready(g, message);
            }
            @Override public void lost(String message) {
                if (generation != g || cameraEpoch != epoch || engine == null) return;
                reset(message + " Connect again to restart.");
            }
        });
    }

    private StableCameraCompositor createPrivateCameraBridge(int g, LabRecoveryAudioGate gate) {
        return StableCameraCompositor.privateLab(mode(), recoveryGraphic, ui,
            new StableCameraCompositor.Observer() {
                boolean current() {
                    return generation == g && engine != null && privateAudioGate == gate
                        && mode() == StreamPolicy.Mode.LAB;
                }

                @Override public void cameraPresented(CameraRecovery.Identity identity) {
                    if (!current()) return;
                    long now = android.os.SystemClock.elapsedRealtime();
                    if ((state == State.PREVIEW && now >= privatePreviewDeadline)
                            || (state == State.PUBLISHING && recoveryDeadline != 0
                                && CameraRecovery.expired(now, recoveryDeadline))) {
                        reset("Camera recovery timed out. No automatic restart.");
                        return;
                    }
                    if (state == State.PUBLISHING && manualSwitch
                        && (!sawDetach || !privateManualCandidateRequested)) return;
                    privateCameraVisible = true;
                    cameraIdentity = identity;
                    if (state == State.PREVIEW) {
                        ready(g, CameraProfile.forVendor(identity.vendor()).label() + " camera preview ready.");
                    } else if (state == State.PUBLISHING) {
                        recoveryDeadline = nextRecoveryAttempt = 0;
                        manualSwitch = sawDetach = privateManualCandidateRequested = false;
                        requestPrivateKeyframe();
                        put(getString(R.string.private_slate_camera_restored_muted));
                        controls();
                    }
                }

                @Override public void slatePresented() {
                    if (!current()) return;
                    privateCameraVisible = false;
                    if (state == State.READY || state == State.CONNECTING) {
                        reset("USB camera lost before publishing. Connect again to restart.");
                        return;
                    }
                    if (state != State.PUBLISHING) return;
                    beginPrivateRecovery();
                    requestPrivateKeyframe();
                }

                @Override public void failure(String ignored) {
                    if (current()) reset("Private camera output failed. Stream stopped.");
                }
            }, gate);
    }

    private void requestPrivateKeyframe() {
        try { engine.requestKeyframe(); } catch (RuntimeException ignored) {}
    }

    private void requestCameraSwitch() {
        if (privateCameraBridge == null || !CameraRecovery.canHold(
            recoveryArmed, state == State.PUBLISHING, activeSynthetic, cameraIdentity) || manualSwitch) return;
        manualSwitch = true;
        privateManualCandidateRequested = false;
        sawDetach = UsbCameraSource.cameraModelAbsent(this, cameraIdentity);
        privateCameraVisible = false;
        privateAudioGate.beforeSlate(); // Close PCM gate now, not after a UI callback.
        beginPrivateRecovery();
        try { privateCameraBridge.showSlate(); }
        catch (RuntimeException ignored) { reset("Could not switch cameras safely. Stream stopped."); }
    }

    private void beginPrivateRecovery() {
        if (recoveryDeadline == 0) {
            long now = android.os.SystemClock.elapsedRealtime();
            recoveryDeadline = now + recoveryHoldMs;
            nextRecoveryAttempt = now + CameraRecovery.INITIAL_DELAY_MS;
        }
        put(manualSwitch ? "Switch camera: unplug the old camera and connect the new one."
            : "Camera lost. Sending reconnecting slate; mic muted.");
        controls();
    }

    private void pollPrivateCamera(int g) {
        StableCameraCompositor bridge = privateCameraBridge;
        if (generation != g || bridge == null || engine == null) return;
        if (mode() != StreamPolicy.Mode.LAB) {
            reset("Private recovery cannot change destinations. Reconnect to continue.");
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        long deadline = state == State.PREVIEW ? privatePreviewDeadline : recoveryDeadline;
        if (deadline != 0 && CameraRecovery.expired(now, deadline)) {
            reset(state == State.PREVIEW ? UsbCameraSource.inspect(this) + " No usable frame arrived. Reconnect and retry."
                : "Camera recovery timed out. Broadcast stopped.");
            return;
        }
        if (manualSwitch && !sawDetach && UsbCameraSource.cameraModelAbsent(this, cameraIdentity)) sawDetach = true;
        if (deadline != 0 && now >= nextRecoveryAttempt && !bridge.candidatePending()
                && bridge.presented() == StableCameraCompositor.Phase.SLATE) {
            CameraRecovery.Identity candidate = UsbCameraSource.soleCamera(this);
            boolean selected = state == State.PREVIEW ? candidate != null
                : CameraRecovery.canStagePrivateRecovery(cameraIdentity, candidate, manualSwitch, sawDetach);
            if (selected && deadline - now >= 1_000) {
                nextRecoveryAttempt = now + CameraRecovery.RETRY_MS;
                try {
                    bridge.warmUsb(this, candidate, Math.min(PRIVATE_INPUT_TIMEOUT_MS, deadline - now));
                    if (manualSwitch) privateManualCandidateRequested = true;
                }
                catch (RuntimeException ignored) { reset("Could not stage the camera safely. Stream stopped."); return; }
            }
        }
        ui.postDelayed(() -> pollPrivateCamera(g), PRIVATE_CAMERA_POLL_MS);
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
        if (privateCameraBridge != null && (m != StreamPolicy.Mode.LAB
                || !privateCameraVisible || !privateAudioGate.canResume())) {
            reset("No ready camera on the private lab route. Connect again to restart.");
            return;
        }
        if (activeSynthetic && m != StreamPolicy.Mode.LAB) {
            put("Synthetic video may only be sent to the Private Wi-Fi lab."); return;
        }
        final String selectedServer = server.getText().toString();
        final String selectedKey = key.getText().toString();
        final String path;
        try { path = StreamPolicy.endpoint(m, selectedServer,selectedKey,labAvailable); }
        catch (IllegalArgumentException error) { put(error.getMessage()); return; }
        final int g = generation;
        if (m == StreamPolicy.Mode.LAB) { launch(g,path); return; }
        new AlertDialog.Builder(this).setTitle(m == StreamPolicy.Mode.TIKTOK ? "Start experimental TikTok LIVE?" : "Start broadcasting?")
            .setMessage((m == StreamPolicy.Mode.TIKTOK ? "Only continue if the official LIVE Center grants your account external encoder access. This sends landscape video and microphone audio to your channel; TikTok may make it public immediately. Metadata and portrait quality are not yet verified." : "This sends live video and microphone audio to the selected platform. Your channel may go public immediately."))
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
        recoveryArmed = privateCameraBridge != null && mode() == StreamPolicy.Mode.LAB;
        state = State.CONNECTING;
        everSent = false;
        reportedBitrate = 0;
        queueBytes = 0;
        requestedBitrate = configuredBitrate;
        requestedFps = StreamPolicy.FPS;
        controller = labAvailable && mode() == StreamPolicy.Mode.LAB && adaptive.isChecked()
            ? new AdaptiveVideoBitrate(configuredBitrate) : null;
        framePressure = controller == null ? null : new AdaptiveFramePressure();
        put("Connecting. Not live yet.");
        controls();
        try { engine.startStream(path); } catch (RuntimeException ignored) { reset("Could not start the stream."); return;}
        ui.postDelayed(() -> {
            if (generation == g && state == State.CONNECTING) reset("No ingest confirmation. Stream stopped.");
        }, 12_000);
    }

    private ConnectChecker checker(int g) {
        return new ConnectChecker() {
            @Override public void onConnectionStarted(String ignored) {}
            @Override public void onConnectionSuccess() {
                ui.post(() -> {
                    if (g != generation || state != State.CONNECTING) return;
                    if (recoveryArmed && (privateAudioGate == null || !privateAudioGate.canResume())) {
                        reset("USB camera lost before publishing. Connect again to restart.");
                        return;
                    }
                    state = State.PUBLISHING;
                    // The encoder may have started before RTMP publish acceptance. Ask for
                    // a fresh IDR now instead of waiting for the next two-second GOP.
                    try { engine.requestKeyframe(); } catch (RuntimeException ignored) {
                        // Some hardware encoders ignore explicit requests; the fixed GOP
                        // and existing bounded video watchdog remain the fallback.
                    }
                    lastVideoPackets = 0;
                    lastVideoAt = android.os.SystemClock.elapsedRealtime();
                    put(recoveryArmed ? "Private lab connected. Mic muted until you press Resume mic."
                        : "Ingest connected. Waiting for video packets.");
                    controls();
                    readMetrics(g);
                });
            }
            @Override public void onConnectionFailed(String ignored) {
                ui.post(() -> { if (g == generation) reset("Ingest connection failed or dropped. No automatic restart."); });
            }
            @Override public void onNewBitrate(long bitrate) { ui.post(() -> { if (g == generation) reportedBitrate = bitrate; }); }
            @Override public void onStreamingStats(StreamingStatsReport report) {
                ui.post(() -> {
                    if (g != generation || state != State.PUBLISHING || engine == null) return;
                    queueBytes = report.getQueueBytesOut();
                    if (controller == null) return;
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

    private void readMetrics(int g) {
        if (g != generation || state != State.PUBLISHING || engine == null) return;
        var client = engine.getStreamClient();
        long sent = client.getSentVideoFrames();
        long now = android.os.SystemClock.elapsedRealtime();
        if (sent > lastVideoPackets) { lastVideoPackets = sent; lastVideoAt = now; }
        if (now - lastVideoAt > 7000) { reset("No video packets for seven seconds. Stream stopped safely."); return; }
        if (sent > 0 && !everSent && recoveryDeadline == 0) {
            everSent = true;
            renderMonitorBadge();
            if (!recoveryArmed) put(mode() == StreamPolicy.Mode.LAB ? "Publishing to private lab."
                : "Video sent to ingest. Check the platform for public playback.");
        }
        stats.setText((reportedBitrate / 1000) + " kb/s up  ·  " + sent + " sent  ·  "
            + client.getDroppedVideoFrames() + " dropped\nTarget: " + (requestedBitrate / 1000)
            + " kb/s  ·  Queue: " + (queueBytes / 1024) + " KiB  ·  FPS cap: " + requestedFps);
        stats.setContentDescription(stats.getText());
        ui.postDelayed(() -> readMetrics(g),1000);
    }
    private void reset(String message) {
        ++generation; // Late callbacks cannot revive a previous stream.
        RtmpStream old = engine;
        StableCameraCompositor oldBridge = privateCameraBridge;
        engine = null;
        controller = null;
        framePressure = null;
        state = State.STOPPED;
        activeSynthetic = false;
        recoveryArmed = false;
        if (privateAudioGate != null) privateAudioGate.stop();
        privateAudioGate = null;
        privateCameraBridge = null;
        cameraIdentity = null;
        manualSwitch = sawDetach = privateCameraVisible = privateManualCandidateRequested = false;
        ++cameraEpoch;
        pendingLabStart = false;
        pendingStart = false;
        if (old != null) {
            try { if (old.isStreaming()) old.stopStream(); } catch (RuntimeException ignored) {}
            if (oldBridge != null) oldBridge.stop();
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

    @Override protected void onStop() {
        ui.removeCallbacks(pollDeviceStatus);
        pendingLabStart = false;
        if (engine != null) reset("App left the foreground. Stream stopped.");
        super.onStop();
    }
}
