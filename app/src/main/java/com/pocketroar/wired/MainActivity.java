package com.pocketroar.wired;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private enum State { IDLE, PREVIEW, READY, CONNECTING, PUBLISHING, STOPPED }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private State state = State.IDLE;
    private int generation = 0;
    private boolean labAvailable;
    private RtmpStream engine;
    private TextView headline, stats, deviceStatus, monitorBadge;
    private StudioUi studio;
    private LinearLayout workspace, monitor, monitorBody;
    private FrameLayout previewFrame;
    private ScrollView settings;
    private KickChatDock chat;
    private Button chatToggle, setupToggle;
    private boolean showChat, showSetup = true, workspaceResumed;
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
    private Button reduceBitrate;
    private DestinationVault vault;
    private TextView platformNote;
    private Spinner overlay;
    private Bitmap chosenImage;
    private EditText server, key;
    private Spinner destination, quality, sourcePicker, outputOrientation;
    private StreamPolicy.Output activeOutput;
    private boolean activeRecoveryOptIn;
    private StreamSourceChoice pendingSourceChoice;
    private PhoneCameraSource phoneCamera;
    private CheckBox pattern, adaptive, keepCameraRecovery;
    private Button recoveryMicButton;
    private StableCameraCompositor cameraBridge;
    private CameraRecovery cameraRecovery;
    private MicrophoneSource recoveryMic;
    private RecoveryMicrophoneRoute recoveryMicRoute;
    private AudioManager recoveryAudioManager;
    private AudioDeviceCallback recoveryAudioCallback;
    private AdaptiveVideoBitrate controller;
    private AdaptiveFramePressure framePressure;
    private NetworkPressureMonitor networkPressure;
    private long queueStatsAt = -1;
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
        LinearLayout root = workspace = new LinearLayout(this);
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

        monitor = new LinearLayout(this);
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
        // The camera SurfaceView remains attached to this one parent through every
        // chat/setup toggle and configuration change; no reconnect or encoder restart.
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        chatToggle = studio.button("Show chat", StudioUi.Action.SECONDARY);
        chatToggle.setId(R.id.show_chat);
        chatToggle.setOnClickListener(v -> {
            if (mode() != StreamPolicy.Mode.KICK) return;
            showChat = !chatVisible();
            if (showChat && portraitWorkspace()) showSetup = false;
            getSharedPreferences("wired-ui",MODE_PRIVATE).edit().putBoolean("showKickChat",showChat).apply();
            configureWorkspace();
        });
        setupToggle = studio.button("Hide setup", StudioUi.Action.SECONDARY);
        setupToggle.setId(R.id.show_setup);
        setupToggle.setOnClickListener(v -> {
            if (engine != null) return;
            showSetup = !showSetup;
            configureWorkspace();
        });
        addAction(toolbar,chatToggle,1,0);
        addAction(toolbar,setupToggle,1,6);
        addSpaced(monitor,toolbar,6);

        monitorBody = new LinearLayout(this);
        monitorBody.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bodySlot = new LinearLayout.LayoutParams(-1,0,1);
        bodySlot.topMargin = dp(7);
        bodySlot.bottomMargin = dp(7);
        monitor.addView(monitorBody,bodySlot);
        preview = new SurfaceView(this);
        preview.setId(R.id.camera_monitor);
        preview.setContentDescription("Camera preview, not the outgoing chat");
        previewFrame = studio.monitor(preview, this::displayedOutput);
        monitorBody.addView(previewFrame,new LinearLayout.LayoutParams(-1,0,1));
        chat = new KickChatDock(this,studio,this::editChatChannel);
        chat.setId(R.id.kick_chat);
        chat.setVisibility(View.GONE);
        monitorBody.addView(chat,new LinearLayout.LayoutParams(-1,0,1));
        String savedChannel = getSharedPreferences("wired-ui",MODE_PRIVATE).getString("kickChatChannel","");
        if (savedChannel != null && !savedChannel.isEmpty()) {
            try { chat.channel(savedChannel); } catch (IllegalArgumentException ignored) {}
        }
        showChat = getSharedPreferences("wired-ui",MODE_PRIVATE).getBoolean("showKickChat",portraitWorkspace());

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
        settings = new ScrollView(this);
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
        sourcePicker = spinner(java.util.Arrays.stream(StreamSourceChoice.values()).map(s -> s.label).toArray(String[]::new));
        sourcePicker.setId(R.id.stream_source_choice);
        sourcePicker.setSelection(StreamSourceChoice.initial(
            PhoneCameraSource.available(this, StreamSourceChoice.PHONE_BACK),
            PhoneCameraSource.available(this, StreamSourceChoice.PHONE_FRONT),
            UsbCameraSource.soleCamera(this) != null).ordinal());
        options.addView(section("CAMERA SOURCE"));
        options.addView(sourcePicker);
        outputOrientation = spinner(java.util.Arrays.stream(StreamPolicy.Output.values()).map(o -> o.label).toArray(String[]::new));
        outputOrientation.setId(R.id.stream_output_orientation);
        outputOrientation.setSelection(StreamPolicy.Output.LANDSCAPE.ordinal());
        options.addView(section("STREAM ORIENTATION"));
        options.addView(outputOrientation);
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
        // Manual in-session lower target, independent of the private ABR lab.
        reduceBitrate = button(getString(R.string.network_reduce_video_bitrate));
        reduceBitrate.setId(R.id.reduce_video_bitrate);
        reduceBitrate.setEnabled(false);
        reduceBitrate.setVisibility(View.INVISIBLE);
        reduceBitrate.setOnClickListener(v -> lowerVideoBitrate());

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
        options.addView(pattern);
        keepCameraRecovery = new CheckBox(this);
        keepCameraRecovery.setText("Keep stream and mic running on camera loss (experimental, up to 20 min)");
        keepCameraRecovery.setTextSize(13);
        keepCameraRecovery.setTextColor(TEXT);
        keepCameraRecovery.setMinimumHeight(dp(48));
        keepCameraRecovery.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        options.addView(keepCameraRecovery);
        recoveryMicButton = button("Mute microphone");
        recoveryMicButton.setVisibility(View.INVISIBLE);
        recoveryMicButton.setOnClickListener(v -> toggleRecoveryMicrophone());

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.START);
        connect = studio.button("Connect source", StudioUi.Action.PRIMARY);
        go = studio.button("Go live", StudioUi.Action.PRIMARY);
        stop = studio.button("Stop", StudioUi.Action.STOP);
        addAction(row, connect, 1.35f, 0);
        addAction(row, go, 1, 7);
        addAction(row, stop, .83f, 7);
        addSpaced(monitor, row, 6);
        LinearLayout streamActions = new LinearLayout(this);
        streamActions.setMinimumHeight(dp(48));
        addAction(streamActions,reduceBitrate,1,0);
        addAction(streamActions,recoveryMicButton,1,6);
        addSpaced(monitor,streamActions,4);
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

        Button privacyPolicy = button(getString(R.string.privacy_policy_action));
        privacyPolicy.setId(R.id.privacy_policy);
        addSpaced(options, privacyPolicy, 4);
        privacyPolicy.setOnClickListener(v -> {
            if (engine != null) { put("Stop the current session before opening the privacy policy."); return; }
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.privacy_policy_url)))); }
            catch (RuntimeException ignored) { put(getString(R.string.privacy_policy_open_failed)); }
        });

        Button openSourceNotices = button("Open-source notices");
        openSourceNotices.setId(R.id.open_source_notices);
        addSpaced(options,openSourceNotices,4);
        openSourceNotices.setOnClickListener(v -> {
            if (engine != null) { put("Stop the current session before opening notices."); return; }
            LegalNotices.open(this);
        });

        connect.setOnClickListener(v -> {
            pendingLabStart = false;
            if (missingPermission()) {
                pendingStart = true;
                pendingSourceChoice = sourceChoice();
                controls();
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
                configureWorkspace();
                controls();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        outputOrientation.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (engine == null && activeOutput == null && preview != null && preview.getParent() instanceof View slot) {
                    slot.requestLayout();
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        sourcePicker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (engine == null && !pendingStart) put(sourceInstruction());
                controls();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        pattern.setOnCheckedChangeListener((view, checked) -> controls());
        setContentView(root);
        configureWorkspace();
        put(sourceInstruction());
        controls();
    }

    private boolean portraitWorkspace() {
        return getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE;
    }

    private boolean chatVisible() {
        return chat != null && destination != null && mode() == StreamPolicy.Mode.KICK &&
            showChat && (!portraitWorkspace() || !showSetup);
    }

    private void configureWorkspace() {
        if (chat == null || destination == null || settings == null) return;
        boolean portrait = portraitWorkspace(), visible = chatVisible();
        boolean kick = mode() == StreamPolicy.Mode.KICK;
        // Changing a SurfaceView's dimensions can disturb the encoder. The layout
        // is configured only while no engine owns it. During a session Show chat
        // updates the content of an already reserved dock, not any parent/size.
        if (engine == null) {
            workspace.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            monitor.setLayoutParams(portrait
                ? new LinearLayout.LayoutParams(-1,showSetup ? -2 : 0,showSetup ? 0f : 1f)
                : new LinearLayout.LayoutParams(0,-1,showSetup ? 3.2f : 1f));
            LinearLayout.LayoutParams settingsSlot = portrait
                ? new LinearLayout.LayoutParams(-1,0,1f) : new LinearLayout.LayoutParams(0,-1,2f);
            if (portrait) settingsSlot.topMargin = dp(9);
            else settingsSlot.setMarginStart(dp(12));
            settings.setLayoutParams(settingsSlot);
            settings.setVisibility(showSetup ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams bodySlot = new LinearLayout.LayoutParams(-1,
                portrait && showSetup ? -2 : 0,portrait && showSetup ? 0f : 1f);
            bodySlot.topMargin = dp(7);
            bodySlot.bottomMargin = dp(7);
            monitorBody.setLayoutParams(bodySlot);

            boolean sideBySide = kick && !portrait;
            monitorBody.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            if (sideBySide) {
                previewFrame.setLayoutParams(new LinearLayout.LayoutParams(0,-1,1));
                LinearLayout.LayoutParams chatSlot = new LinearLayout.LayoutParams(0,-1,2.1f);
                chatSlot.setMarginStart(dp(8));
                chat.setLayoutParams(chatSlot);
            } else if (portrait) {
                // Fixed portrait monitor slot even when Setup is open. The
                // SurfaceView never changes size when the chat changes visibility.
                int screenDp = getResources().getConfiguration().screenHeightDp;
                int previewDp = Math.max(90,Math.min(132,screenDp / 6));
                previewFrame.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(previewDp)));
                LinearLayout.LayoutParams chatSlot = new LinearLayout.LayoutParams(-1,0,1);
                chatSlot.topMargin = dp(8);
                chat.setLayoutParams(chatSlot);
            } else previewFrame.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));
            chat.setVisibility(kick && (!portrait || !showSetup) ? View.VISIBLE : View.GONE);
        }
        boolean dockAvailable = chat.getVisibility() == View.VISIBLE;
        chat.enabled(visible && dockAvailable && workspaceResumed);
        chatToggle.setVisibility(kick ? View.VISIBLE : View.GONE);
        chatToggle.setEnabled(engine == null || dockAvailable);
        chatToggle.setText(visible && dockAvailable ? "Hide chat" : "Show chat");
        chatToggle.setContentDescription(visible && dockAvailable ? "Hide Kick chat" : "Show Kick chat");
        setupToggle.setEnabled(engine == null);
        setupToggle.setText(engine != null ? "Setup locked" : showSetup ? "Hide setup" : "Show setup");
    }

    private void editChatChannel() {
        if (mode() != StreamPolicy.Mode.KICK) return;
        EditText handle = field("Public Kick username",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        handle.setText(chat.channel());
        handle.setSingleLine(true);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20),dp(8),dp(20),dp(4));
        TextView description = studio.text("Read-only public chat. Never enter a password, token, or stream key.",13,SECONDARY);
        form.addView(description);
        addSpaced(form,handle,10);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Kick chat channel").setView(form)
            .setNegativeButton("Cancel",null).setNeutralButton("Clear",(d,w) -> {
                chat.clearChannel();
                getSharedPreferences("wired-ui",MODE_PRIVATE).edit().remove("kickChatChannel").apply();
            }).setPositiveButton("Use channel",null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            try {
                String entered = handle.getText().toString();
                if (key != null && entered.trim().equals(key.getText().toString().trim()))
                    throw new IllegalArgumentException("A stream key is not a public channel.");
                String value = KickChatPolicy.channel(entered);
                chat.channel(value);
                getSharedPreferences("wired-ui",MODE_PRIVATE).edit().putString("kickChatChannel",value).apply();
                dialog.dismiss();
            } catch (IllegalArgumentException ex) { handle.setError(ex.getMessage()); }
        }));
        dialog.show();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        configureWorkspace();
    }

    private StreamSourceChoice sourceChoice() {
        int selected = sourcePicker == null ? -1 : sourcePicker.getSelectedItemPosition();
        return selected < 0 || selected >= StreamSourceChoice.values().length
            ? StreamSourceChoice.PHONE_BACK : StreamSourceChoice.values()[selected];
    }
    private String sourceInstruction() {
        return sourceChoice() == StreamSourceChoice.USB
            ? "Connect one external camera in USB Streaming (Sony) or Webcam mode (DJI), then tap Connect source."
            : "Select a phone camera, then tap Connect source. No USB camera required.";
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
            StreamSourceChoice requested = pendingSourceChoice;
            pendingSourceChoice = null;
            if (!missingPermission() && requested == sourceChoice()) { controls(); prepare(); }
            else {
                pendingLabStart = false;
                put(missingPermission() ? "Camera and microphone permission are required. Tap Connect source to retry."
                    : "Camera selection changed. Tap Connect source again.");
                controls();
            }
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
            put(getString(R.string.graphic_ready_disclosure));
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
                if (cameraRecovery != null && cameraRecovery.holding())
                    studio.pill(monitorBadge, "CAMERA RECONNECT", AMBER, AMBER_SHADE);
                else if (networkPressure != null && networkPressure.status() == NetworkPressureMonitor.Status.AUDIO_DROPS)
                    studio.pill(monitorBadge,getString(R.string.network_badge_audio_drops),AMBER,AMBER_SHADE);
                else if (networkPressure != null && networkPressure.status() == NetworkPressureMonitor.Status.CONGESTED)
                    studio.pill(monitorBadge,getString(R.string.network_badge_pressure),AMBER,AMBER_SHADE);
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
            : "Preview only · " + displayedOutput().resolutionLabel() + ". Nothing is being sent.");
        stats.setContentDescription(stats.getText());
    }
    private void controls() {
        renderMonitorBadge();
        boolean idle = engine == null;
        connect.setEnabled(idle && !pendingStart);
        checkUsb.setEnabled(idle && sourceChoice() == StreamSourceChoice.USB);
        checkUsb.setVisibility(sourceChoice() == StreamSourceChoice.USB ? View.VISIBLE : View.GONE);
        sourcePicker.setEnabled(idle && !pendingStart);
        outputOrientation.setEnabled(idle && !pendingStart);
        creatorSetup.setEnabled(idle);
        kickDraft.setEnabled(idle);
        boolean editable = canEditDestination();
        saveDestination.setEnabled(editable);
        forgetDestination.setEnabled(editable);
        go.setEnabled(state == State.READY && (!activeSynthetic || mode() == StreamPolicy.Mode.LAB));
        quickLab.setEnabled(labAvailable && mode() == StreamPolicy.Mode.LAB && ((idle && !pendingStart) || state == State.READY));
        stop.setEnabled(!idle);
        quality.setEnabled(idle);
        adaptive.setEnabled(idle);
        overlay.setEnabled(idle);
        pickOverlay.setEnabled(idle);
        destination.setEnabled(editable);
        pattern.setEnabled(idle);
        boolean wiredRecovery = labAvailable && sourceChoice() == StreamSourceChoice.USB && !pattern.isChecked();
        keepCameraRecovery.setEnabled(idle && wiredRecovery);
        keepCameraRecovery.setVisibility(wiredRecovery ? View.VISIBLE : View.GONE);
        if (recoveryMicButton != null) {
            recoveryMicButton.setVisibility(recoveryMic != null ? View.VISIBLE : View.INVISIBLE);
            recoveryMicButton.setEnabled(recoveryMic != null && state == State.PUBLISHING);
            if (recoveryMic != null) recoveryMicButton.setText(recoveryMic.isMuted() ? "Resume microphone" : "Mute microphone");
        }
        server.setEnabled(editable);
        key.setEnabled(editable);
        updateReliefControl();
        reduceBitrate.setVisibility(state == State.PUBLISHING ? View.VISIBLE : View.INVISIBLE);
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
            pendingSourceChoice = sourceChoice();
            controls();
            requestPermissions(new String[]{Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO},PERMS);
        } else prepare();
    }

    private StreamPolicy.Output selectedOutput() {
        return outputOrientation == null || outputOrientation.getSelectedItemPosition() != StreamPolicy.Output.PORTRAIT.ordinal()
            ? StreamPolicy.Output.LANDSCAPE : StreamPolicy.Output.PORTRAIT;
    }
    private StreamPolicy.Output displayedOutput() { return activeOutput != null ? activeOutput : selectedOutput(); }

    private void prepare() {
        if (engine != null || !preview.getHolder().getSurface().isValid()) { pendingLabStart = false; return; }
        if (missingPermission()) { pendingLabStart = false; put("Camera and microphone permission are required. Tap Connect source to retry."); return; }
        final StreamSourceChoice selectedSource = sourceChoice();
        final boolean synthetic = labAvailable && pattern.isChecked();
        if (!synthetic && selectedSource.phone() && !PhoneCameraSource.available(this, selectedSource)) {
            pendingLabStart = false;
            put(selectedSource.label + " unavailable. Choose another camera and tap Connect source."); return;
        }
        if (synthetic && mode() != StreamPolicy.Mode.LAB) {
            pendingLabStart = false; put("Select Private Wi-Fi lab to use synthetic video."); return;
        }
        int overlayMode = overlay.getSelectedItemPosition();
        if (overlayMode == 2 && chosenImage == null) {
            pendingLabStart = false; put("Choose a custom graphic or select Overlay off."); return;
        }
        if (portraitWorkspace()) {
            showSetup = false;
            configureWorkspace();
        }
        final int g = ++generation;
        activeSynthetic = synthetic;
        final StreamPolicy.Output output = selectedOutput();
        activeOutput = output; // One immutable decision until reset()/stop.
        final boolean recover = selectedSource == StreamSourceChoice.USB
            && CameraRecovery.canArm(labAvailable, synthetic, keepCameraRecovery.isChecked());
        activeRecoveryOptIn = recover;
        final boolean wiredBridge = !synthetic && selectedSource == StreamSourceChoice.USB && (recover || output.portrait());
        try {
            MicrophoneSource audio = new MicrophoneSource();
            VideoSource source;
            if (wiredBridge) {
                cameraRecovery = new CameraRecovery(android.os.SystemClock.elapsedRealtime());
                recoveryMic = audio;
                source = cameraBridge = createCameraBridge(g, recover, output);
            } else if (synthetic) {
                audio.mute(); // Do not transmit microphone audio in a synthetic lab benchmark.
                source = new PatternSource(() -> ui.post(() -> ready(g, "Synthetic source ready (lab only).")), output);
            } else if (selectedSource.phone()) {
                source = phoneCamera = new PhoneCameraSource(getApplicationContext(), ui, new CameraInputSource.Observer() {
                    @Override public void waiting(String message) { if (generation == g) put(message); }
                    @Override public void ready(String message) { MainActivity.this.ready(g, message); }
                    @Override public void lost(String message) { if (generation == g) reset(message + " Connect again to restart."); }
                }, selectedSource, output);
            } else {
                source = new UsbCameraSource(getApplicationContext(), ui, new CameraInputSource.Observer() {
                    @Override public void waiting(String message) { if (generation == g) put(message); }
                    @Override public void ready(String message) { MainActivity.this.ready(g, message); }
                    @Override public void lost(String message) { if (generation == g) reset(message + " Connect again to restart."); }
                });
            }
            RtmpStream s = new RtmpStream(getApplicationContext(), checker(g), source, audio);
            engine = s;
            s.setVideoCodec(VideoCodec.H264);
            s.getStreamClient().setLogs(false);
            s.getStreamClient().setTlsHostVerification(true); // RTMPS must verify certificate hostname.
            s.getStreamClient().setReTries(0);
            int b = StreamPolicy.bitrate(quality.getSelectedItemPosition());
            configuredBitrate = b;
            if (!s.prepareVideo(StreamPolicy.WIDTH,StreamPolicy.HEIGHT,b,StreamPolicy.FPS,StreamPolicy.KEYFRAME_SECONDS,output.rotation())
                || !s.prepareAudio(StreamPolicy.MIC_HZ,true,StreamPolicy.MIC_BITS)) {
                reset(selectedSource.phone() && !synthetic
                    ? "This phone camera could not accept a supported landscape mode or the microphone settings. Try another source."
                    : "This device did not accept " + output.resolutionLabel() + " video or 48 kHz stereo audio. Stop and choose another orientation/source."); return;
            }
            if (wiredBridge) {
                startRecoveryMicrophoneRouting(g);
                refreshRecoveryMicrophone(false);
            }
            state = State.PREVIEW;
            put(synthetic ? "Starting private lab pattern…" : selectedSource.phone()
                ? "Waiting for moving phone camera images…" : "Waiting for a real USB camera frame…");
            s.startPreview(preview,false);
            configureWorkspace();
            if (wiredBridge) ui.post(() -> pollCameraRecovery(g));
            if (overlayMode != 0) {
                Bitmap graphic = overlayMode == 1 ? brandMark() : chosenImage.copy(Bitmap.Config.ARGB_8888, false);
                ImageFilterRender filter = new ImageFilterRender();
                float ratio = (float) graphic.getWidth() / graphic.getHeight();
                float outputRatio = (float) output.width() / output.height();
                float w = Math.min(21f, 20f * ratio / outputRatio);
                float h = Math.min(20f, w * outputRatio / ratio);
                filter.setImage(graphic);
                filter.setScale(w,h);
                filter.setPosition(100f-w-3f,3f);
                s.getGlInterface().setFilter(filter);
            }
            updatePreviewStats();
            controls();
            if (!wiredBridge) ui.postDelayed(() -> {
                if (generation == g && state == State.PREVIEW)
                    reset(source instanceof UsbCameraSource usb ? usb.timeoutMessage()
                        : source instanceof PhoneCameraSource ? "No moving phone camera frame arrived. Connect again or choose another camera."
                        : "No usable test frame arrived.");
            }, 20_000);
        } catch (RuntimeException ignored) {
            reset("Could not start the preview or the encoder.");
        }
    }

    private void startRecoveryMicrophoneRouting(int g) {
        recoveryMicRoute = new RecoveryMicrophoneRoute();
        recoveryAudioManager = getSystemService(AudioManager.class);
        if (recoveryAudioManager == null) return;
        recoveryAudioCallback = new AudioDeviceCallback() {
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { changed(); }
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                if (generation != g || recoveryAudioCallback != this) return;
                RecoveryMicrophoneRoute route = recoveryMicRoute;
                if (route != null) for (AudioDeviceInfo device : removed) {
                    if (device.isSource() && usbAudioInput(device.getType()))
                        route.removedUsbInput(device.getId());
                }
                changed();
            }
            private void changed() {
                if (generation == g && recoveryAudioCallback == this) refreshRecoveryMicrophone(true);
            }
        };
        try { recoveryAudioManager.registerAudioDeviceCallback(recoveryAudioCallback, ui); }
        catch (RuntimeException ignored) { recoveryAudioCallback = null; } // Existing recovery poll is the fallback.
    }

    private static boolean usbAudioInput(int type) {
        return type == AudioDeviceInfo.TYPE_USB_DEVICE || type == AudioDeviceInfo.TYPE_USB_HEADSET
            || type == AudioDeviceInfo.TYPE_USB_ACCESSORY;
    }

    private boolean applyRecoveryMicrophone(RecoveryMicrophoneRoute.Input input,
                                             Map<Integer, AudioDeviceInfo> actual) {
        if (recoveryMic == null) return false;
        try {
            AudioDeviceInfo device = actual.get(input.id());
            if (input.kind() != RecoveryMicrophoneRoute.Kind.DEFAULT && device == null) return false;
            return recoveryMic.setPreferredDevice(device);
        } catch (RuntimeException ignored) { return false; }
    }

    /** Route the existing AudioRecord, not the encoder/stream. USB enumeration may lag video. */
    private void refreshRecoveryMicrophone(boolean force) {
        RecoveryMicrophoneRoute route = recoveryMicRoute;
        if (route == null || recoveryMic == null || recoveryAudioManager == null) return;
        try {
            List<RecoveryMicrophoneRoute.Input> inputs = new ArrayList<>();
            Map<Integer, AudioDeviceInfo> actual = new HashMap<>();
            for (AudioDeviceInfo device : recoveryAudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                if (!device.isSource()) continue;
                RecoveryMicrophoneRoute.Kind kind = usbAudioInput(device.getType())
                    ? RecoveryMicrophoneRoute.Kind.USB
                    : device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC ? RecoveryMicrophoneRoute.Kind.PHONE : null;
                if (kind == null) continue;
                actual.put(device.getId(), device);
                inputs.add(new RecoveryMicrophoneRoute.Input(device.getId(), kind));
            }
            boolean cameraPresent = cameraRecovery != null && cameraRecovery.ready()
                && cameraBridge != null && cameraBridge.cameraAvailable();
            long now = android.os.SystemClock.elapsedRealtime();
            RecoveryMicrophoneRoute.Input before = route.accepted();
            CameraRecovery.Identity current = cameraPresent ? cameraRecovery.presentedIdentity() : null;
            UsbCaptureTopology.Presented topology = UsbCameraSource.cameraMicrophoneTopology(this, current);
            RecoveryMicrophoneRoute.CameraAttachment attachment = current == null ? null
                : new RecoveryMicrophoneRoute.CameraAttachment(current.toString(),
                    topology != null && topology.hasCaptureInterface(),
                    topology != null && topology.uniqueCaptureAttachment());
            RecoveryMicrophoneRoute.Input target = route.next(inputs, attachment, now, force);
            if (target == null) return;
            boolean accepted = applyRecoveryMicrophone(target, actual);
            route.applied(target, accepted, now);
            if (!accepted) {
                // If USB routing is temporarily refused, continue with the internal mic
                // and retry the USB preference on the existing poll/device callbacks.
                RecoveryMicrophoneRoute.Input fallback = route.fallback(inputs);
                boolean fallbackAccepted = !fallback.equals(target) && applyRecoveryMicrophone(fallback, actual);
                if (fallbackAccepted) route.fallbackApplied(fallback, true);
                else if (!target.equals(RecoveryMicrophoneRoute.DEFAULT)
                    && applyRecoveryMicrophone(RecoveryMicrophoneRoute.DEFAULT, actual))
                    route.fallbackApplied(RecoveryMicrophoneRoute.DEFAULT, true);
            }
            if (!java.util.Objects.equals(before, route.accepted())) {
                android.util.Log.i("PocketRoarMic", "Recovery microphone preference: " + recoveryMicrophoneDescription());
                if (state == State.PUBLISHING) put("Microphone: " + recoveryMicrophoneDescription() + ".");
            }
        } catch (RuntimeException ignored) { /* A temporary routing query must not interrupt the stream. */ }
    }

    private String recoveryMicrophoneDescription() {
        if (recoveryMic != null && recoveryMic.isMuted()) return "muted";
        RecoveryMicrophoneRoute.Input input = recoveryMicRoute == null ? null : recoveryMicRoute.accepted();
        if (input == null || input.kind() == RecoveryMicrophoneRoute.Kind.DEFAULT) return "Android default routing";
        return input.kind() == RecoveryMicrophoneRoute.Kind.USB ? "USB camera input preferred" : "phone input preferred";
    }

    private void stopRecoveryMicrophoneRouting() {
        if (recoveryAudioManager != null && recoveryAudioCallback != null) {
            try { recoveryAudioManager.unregisterAudioDeviceCallback(recoveryAudioCallback); }
            catch (RuntimeException ignored) { }
        }
        recoveryAudioCallback = null;
        recoveryAudioManager = null;
        recoveryMicRoute = null;
    }

    private void toggleRecoveryMicrophone() {
        MicrophoneSource audio = recoveryMic;
        if (audio == null || state != State.PUBLISHING) return;
        try {
            if (audio.isMuted()) {
                if (missingPermission()) { put("Microphone permission is required to resume audio."); return; }
                audio.unMute();
            } else audio.mute();
            put(audio.isMuted() ? "Microphone muted." : "Microphone resumed (" + recoveryMicrophoneDescription() + ").");
            controls();
        } catch (RuntimeException ignored) { put("Could not change microphone state. Stop to end the stream."); }
    }

    private StableCameraCompositor createCameraBridge(int g, boolean recover, StreamPolicy.Output output) {
        StableCameraCompositor.Observer observer = new StableCameraCompositor.Observer() {
            boolean current() { return generation == g && cameraBridge != null && cameraRecovery != null && engine != null; }
            @Override public void cameraPresented(CameraRecovery.Identity identity) {
                if (!current()) return;
                long now = android.os.SystemClock.elapsedRealtime();
                if (!cameraRecovery.presented(identity, now)) {
                    // A stale candidate is not an ingest failure: keep the existing output on slate.
                    cameraBridge.showSlate(); return;
                }
                refreshRecoveryMicrophone(true);
                if (state == State.PREVIEW) {
                    ready(g, CameraProfile.forVendor(identity.vendor()).label() + " camera preview ready: " + output.resolutionLabel() + ".");
                } else if (state == State.PUBLISHING) {
                    recoveryKeyframe();
                    put("USB camera restored on the same stream; microphone " + recoveryMicrophoneDescription() + ".");
                    controls();
                }
            }
            @Override public void slatePresented() {
                if (!current() || state == State.PREVIEW) return;
                if (state != State.PUBLISHING) {
                    reset("USB camera lost before broadcasting. Connect again to restart."); return;
                }
                if (!recover) {
                    reset("USB camera disconnected. Stream stopped; reconnect source. Recovery was not enabled."); return;
                }
                if (!cameraRecovery.cameraLost(true, android.os.SystemClock.elapsedRealtime())) {
                    reset("Camera recovery timed out. Broadcast stopped."); return;
                }
                refreshRecoveryMicrophone(true);
                recoveryKeyframe();
                put("Camera disconnected. Sending reconnecting slate; microphone " + recoveryMicrophoneDescription() + ".");
                controls();
            }
            @Override public void candidateRetired(CameraRecovery.Identity attachment, boolean permissionDenied) {
                if (current()) {
                    cameraRecovery.retired(attachment, permissionDenied, android.os.SystemClock.elapsedRealtime());
                    if (permissionDenied) put("USB permission denied. Reconnect the camera to retry."
                        + (state == State.PUBLISHING && recover ? " Broadcast remains on slate." : ""));
                }
            }
            @Override public void failure(String ignored) {
                if (current()) reset("Camera/slate output failed. Stream stopped safely.");
            }
        };
        return recover ? StableCameraCompositor.experimental(true, ui, observer, output)
            : StableCameraCompositor.forPortrait(ui, observer, output);
    }

    private void recoveryKeyframe() {
        try { if (engine != null) engine.requestKeyframe(); } catch (RuntimeException ignored) {}
    }

    private void pollCameraRecovery(int g) {
        StableCameraCompositor bridge = cameraBridge;
        CameraRecovery recovery = cameraRecovery;
        if (generation != g || bridge == null || recovery == null || engine == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (recovery.expired(now)) {
            reset(state == State.PREVIEW ? UsbCameraSource.inspect(this) + " No usable frame arrived. Reconnect and retry."
                : "Camera recovery timed out after 20 minutes. Broadcast stopped."); return;
        }
        if (bridge.presented() == StableCameraCompositor.Phase.SLATE) {
            CameraRecovery.Identity candidate = UsbCameraSource.soleCamera(this);
            if (recovery.canAttempt(candidate, bridge.candidatePending(), now)) {
                try { if (!bridge.warmUsb(this, candidate, recovery.beginAttempt(candidate, now))) recovery.retired(now); }
                catch (RuntimeException ignored) {
                    // Local camera staging failure is recoverable. The compositor
                    // separately reports fatal output errors via failure().
                    recovery.retired(candidate, false, now);
                    put("Could not stage USB camera yet. Continuing reconnecting slate.");
                }
            }
        }
        refreshRecoveryMicrophone(false);
        ui.postDelayed(() -> pollCameraRecovery(g), CameraRecovery.POLL_MS);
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
        if (cameraBridge != null && !cameraBridge.cameraAvailable()) {
            put("Wait for a real USB camera preview before starting."); return;
        }
        if (phoneCamera != null && !phoneCamera.readyNow()) {
            reset("Phone camera preview is no longer ready. Connect source again."); return;
        }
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
        if (m == StreamPolicy.Mode.LAB) { launch(g,path); return; }
        new AlertDialog.Builder(this).setTitle(m == StreamPolicy.Mode.TIKTOK ? "Start experimental TikTok LIVE?" : "Start broadcasting?")
            .setMessage((m == StreamPolicy.Mode.TIKTOK ? "Only continue if the official LIVE Center grants your account external encoder access. This sends video and microphone audio to your channel; TikTok may make it public immediately. Destination support for the selected output is not independently verified." : getString(R.string.broadcast_privacy_confirmation))
                + "\n\nOutput: " + displayedOutput().resolutionLabel() + ". Stop before changing orientation."
                + (!activeRecoveryOptIn ? "" : "\n\nExperimental recovery keeps the existing broadcast and microphone running on a reconnecting slate for up to 20 minutes. Use Mute microphone or Stop at any time. The USB camera microphone is preferred when available; the phone microphone is the fallback during recovery. Android controls the actual input route."))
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
        if (cameraBridge != null && !cameraBridge.cameraAvailable()) {
            put("Camera preview is no longer ready. Connect again."); return;
        }
        if (phoneCamera != null && !phoneCamera.readyNow()) {
            reset("Phone camera preview is no longer ready. Connect source again."); return;
        }
        state = State.CONNECTING;
        everSent = false;
        reportedBitrate = 0;
        queueBytes = -1;
        queueStatsAt = -1;
        networkPressure = new NetworkPressureMonitor();
        requestedBitrate = configuredBitrate;
        requestedFps = StreamPolicy.FPS;
        sessionDiagnostics = new SessionDiagnostics(android.os.SystemClock.elapsedRealtime(), requestedBitrate, requestedFps);
        sessionDiagnostics.device(lastDeviceSnapshot);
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
                    state = State.PUBLISHING;
                    refreshRecoveryMicrophone(true);
                    // The encoder may have started before RTMP publish acceptance. Ask for
                    // a fresh IDR now instead of waiting for the next two-second GOP.
                    try { engine.requestKeyframe(); } catch (RuntimeException ignored) {
                        // Some hardware encoders ignore explicit requests; the fixed GOP
                        // and existing bounded video watchdog remain the fallback.
                    }
                    lastVideoPackets = 0;
                    lastVideoAt = android.os.SystemClock.elapsedRealtime();
                    put("Ingest connected. Waiting for video packets.");
                    controls();
                    readMetrics(g);
                });
            }
            @Override public void onConnectionFailed(String ignored) {
                ui.post(() -> { if (g == generation) reset("Ingest connection failed or dropped. No automatic restart."); });
            }
            @Override public void onNewBitrate(long bitrate) {
                ui.post(() -> {
                    if (g != generation) return;
                    reportedBitrate = bitrate;
                    if (sessionDiagnostics != null) sessionDiagnostics.throughput(bitrate);
                });
            }
            @Override public void onStreamingStats(StreamingStatsReport report) {
                final long sampleAt = android.os.SystemClock.elapsedRealtime();
                ui.post(() -> {
                    if (g != generation || state != State.PUBLISHING || engine == null || sampleAt < queueStatsAt) return;
                    queueBytes = report.getQueueBytesOut();
                    queueStatsAt = sampleAt;
                    if (sessionDiagnostics != null) sessionDiagnostics.queue(queueBytes);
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

    private void readMetrics(int g) {
        if (g != generation || state != State.PUBLISHING || engine == null) return;
        var client = engine.getStreamClient();
        long sent = client.getSentVideoFrames();
        long dropped = client.getDroppedVideoFrames();
        long droppedAudio = client.getDroppedAudioFrames();
        if (sessionDiagnostics != null) sessionDiagnostics.packets(sent, client.getSentAudioFrames(),
            dropped, droppedAudio);
        long now = android.os.SystemClock.elapsedRealtime();
        if (networkPressure != null) {
            var previous = networkPressure.status();
            var current = networkPressure.observe(now,queueStatsAt,queueBytes,requestedBitrate,dropped,droppedAudio);
            if (sessionDiagnostics != null) sessionDiagnostics.networkPressure(current);
            if (previous != current) renderMonitorBadge();
        }
        updateReliefControl();
        if (sent > lastVideoPackets) { lastVideoPackets = sent; lastVideoAt = now; }
        if (now - lastVideoAt > 7000) { reset("No video packets for seven seconds. Stream stopped safely."); return; }
        if (sent > 0 && !everSent) {
            everSent = true;
            renderMonitorBadge();
            if (cameraRecovery == null || !cameraRecovery.holding())
                put(mode() == StreamPolicy.Mode.LAB ? "Publishing to private lab." : "Video sent to ingest. Check the platform for public playback.");
        }
        stats.setText((reportedBitrate / 1000) + " kb/s up  ·  " + sent + " sent  ·  "
            + dropped + " dropped\nTarget: " + (requestedBitrate / 1000)
            + " kb/s  ·  Queue: " + (queueBytes < 0 || networkPressure == null || networkPressure.estimatedQueueMs() < 0
                ? "—" : queueBytes / 1024 + " KiB") + "  ·  FPS cap: " + requestedFps
            + "  ·  " + getString(pressureText()));
        stats.setContentDescription(stats.getText());
        ui.postDelayed(() -> readMetrics(g),1000);
    }
    private int pressureText() {
        if (networkPressure == null) return R.string.network_status_unknown;
        return switch (networkPressure.status()) {
            case UNKNOWN -> R.string.network_status_unknown;
            case CLEAR -> R.string.network_status_clear;
            case CONGESTED -> R.string.network_status_pressure;
            case AUDIO_DROPS -> R.string.network_status_audio_drops;
        };
    }
    private int reliefTarget() {
        // The private adaptive experiment owns its own bitrate and frame
        // pressure changes. Never race it with a manual lower-target request.
        if (state != State.PUBLISHING || engine == null || controller != null || networkPressure == null) return 0;
        return networkPressure.lowerTarget(android.os.SystemClock.elapsedRealtime(),requestedBitrate);
    }
    private void updateReliefControl() {
        if (reduceBitrate == null) return;
        int target = reliefTarget();
        if (reduceBitrate.isEnabled() != (target > 0)) reduceBitrate.setEnabled(target > 0);
        String label = target > 0 ? getString(R.string.network_reduce_to,target / 1000)
            : getString(R.string.network_reduce_video_bitrate);
        if (!label.contentEquals(reduceBitrate.getText())) reduceBitrate.setText(label);
    }
    private void lowerVideoBitrate() {
        int target = reliefTarget();
        if (target <= 0 || networkPressure == null || engine == null) return;
        try {
            // RootEncoder's request has no positive hardware acknowledgment.
            // No reconnect, audio modification or encoded packet deletion.
            engine.setVideoBitrateOnFly(target);
            requestedBitrate = target;
            networkPressure.requested(android.os.SystemClock.elapsedRealtime());
            if (sessionDiagnostics != null) sessionDiagnostics.request(requestedBitrate,requestedFps);
            put(getString(R.string.network_lower_requested,target / 1000));
        } catch (RuntimeException ignored) {
            networkPressure.codecUnavailable();
            put(getString(R.string.network_lower_failed));
        }
        updateReliefControl();
    }
    private void reset(String message) {
        ++generation; // Late callbacks cannot revive a previous stream.
        if (sessionDiagnostics != null) sessionDiagnostics.finish(android.os.SystemClock.elapsedRealtime());
        RtmpStream old = engine;
        engine = null;
        activeOutput = null;
        activeRecoveryOptIn = false;
        stopRecoveryMicrophoneRouting();
        if (cameraRecovery != null) cameraRecovery.close();
        cameraRecovery = null;
        cameraBridge = null;
        phoneCamera = null;
        pendingSourceChoice = null;
        recoveryMic = null;
        controller = null;
        framePressure = null;
        networkPressure = null;
        queueStatsAt = -1;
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
        // Stop never leaves a background chat page alive. The public handle and
        // preference are retained, but this session's chat must be deliberately reopened.
        showChat = false;
        showSetup = true;
        if (chat != null) chat.enabled(false);
        configureWorkspace();
        put(message);
        controls();
        if (preview != null && preview.getParent() instanceof View slot) slot.requestLayout();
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
        workspaceResumed = true;
        configureWorkspace();
        ui.removeCallbacks(pollDeviceStatus);
        pollDeviceStatus.run();
    }

    @Override protected void onStop() {
        workspaceResumed = false;
        if (chat != null) chat.enabled(false);
        ui.removeCallbacks(pollDeviceStatus);
        pendingLabStart = false;
        if (engine != null) reset("App left the foreground. Stream stopped.");
        super.onStop();
    }
}
