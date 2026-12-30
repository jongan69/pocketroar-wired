package com.pocketroar.wired;

import android.Manifest;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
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

public final class MainActivity extends ComponentActivity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean labAvailable;
    private TextView headline, stats, deviceStatus, monitorBadge, settingsStatus;
    private StudioUi studio;
    private LinearLayout workspace, monitor, monitorBody;
    private FrameLayout previewFrame;
    private TextView fallbackFeedbackBanner;
    private final FallbackFeedback fallbackFeedback=new FallbackFeedback();
    private final Runnable clearFallbackFeedback=()->{if(fallbackFeedbackBanner!=null)fallbackFeedbackBanner.setVisibility(View.INVISIBLE);};
    private ScrollView settings;
    private KickChatDock chat;
    private YouTubeChatDock youtube;
    private boolean showYouTubeChat;
    private Button chatToggle, setupToggle;
    private boolean showChat, showSetup, workspaceResumed;
    private final OnBackPressedCallback settingsBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (StudioHomePolicy.interceptsBack(workspaceResumed,showSetup,sessionView.active())) {
                closeSettings();
            } else {
                // A late callback must not intercept Home/active stream or recurse.
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        }
    };
    private DeviceStatusReader deviceStatusReader;
    private DeviceReadiness.Snapshot lastDeviceSnapshot;
    private final Runnable pollDeviceStatus = new Runnable() {
        @Override public void run() {
            lastDeviceSnapshot = deviceStatusReader.read();
            if(streamService!=null)streamService.session().device(lastDeviceSnapshot);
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
    private java.util.List<DestinationProfile> destinationProfiles;
    private StreamPolicy.Mode loadedDestination;
    private StreamSourceChoice pendingSourceChoice;
    private CheckBox pattern, adaptive, labAdaptive, keepCameraRecovery, phoneFallback;
    private Button recoveryMicButton;
    private boolean pendingStart,pendingLabStart;
    private StreamSession.View sessionView=StreamSession.View.idle();
    private StreamForegroundService streamService;
    private boolean serviceBound, activityResumed, forcePreviewLayout;
    private final Object previewOwner=new Object();
    private final java.util.function.Consumer<StreamSession.View> sessionListener=this::onSessionView;
    private static final int PERMS = 72;
    private static final int NOTIFY_PERMISSION = 74;
    private static final int PICK_GRAPHIC = 73;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Lifecycle-bound AndroidX callback bridges legacy button and API 33+
        // platform Back, including Android 16 predictive gesture handling.
        getOnBackPressedDispatcher().addCallback(this, settingsBack);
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
            if (!hasChatDock()) return;
            boolean yt = mode() == StreamPolicy.Mode.YOUTUBE;
            boolean show = !chatVisible();
            if (yt) showYouTubeChat = show;
            else showChat = show;
            if (show && portraitWorkspace()) showSetup = false;
            getSharedPreferences("wired-ui",MODE_PRIVATE).edit()
                .putBoolean(yt ? "showYouTubeChat" : "showKickChat",show).apply();
            configureWorkspace();
        });
        setupToggle = studio.button("Settings", StudioUi.Action.SECONDARY);
        setupToggle.setId(R.id.show_setup);
        setupToggle.setOnClickListener(v -> {
            if (!StudioHomePolicy.canOpenSettings(sessionView.active(),pendingStart)) return;
            showSetup = true;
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
        // Fixed-layer transient source feedback; never changes the preview parent or aspect.
        fallbackFeedbackBanner=studio.text("",13,TEXT);
        fallbackFeedbackBanner.setGravity(Gravity.CENTER);
        fallbackFeedbackBanner.setMinimumHeight(dp(48));
        fallbackFeedbackBanner.setPadding(dp(8),dp(6),dp(8),dp(6));
        fallbackFeedbackBanner.setBackground(studio.shape(PANEL,8,STROKE));
        fallbackFeedbackBanner.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        fallbackFeedbackBanner.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams feedbackSlot=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        feedbackSlot.setMargins(dp(6),dp(6),dp(6),0);
        previewFrame.addView(fallbackFeedbackBanner,feedbackSlot);
        monitorBody.addView(previewFrame,new LinearLayout.LayoutParams(-1,0,1));
        chat = new KickChatDock(this,studio,this::editChatChannel);
        chat.setId(R.id.kick_chat);
        chat.setVisibility(View.GONE);
        monitorBody.addView(chat,new LinearLayout.LayoutParams(-1,0,1));
        if (YouTubeChatDock.SUPPORTED) {
            youtube = new YouTubeChatDock(this,studio);
            youtube.setVisibility(View.GONE);
            monitorBody.addView(youtube,new LinearLayout.LayoutParams(-1,0,1));
            showYouTubeChat = getSharedPreferences("wired-ui",MODE_PRIVATE).getBoolean("showYouTubeChat",portraitWorkspace());
        }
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
            CharSequence metrics = sessionView.metrics().isEmpty() ? stats.getText() : sessionView.metrics();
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
        LinearLayout settingsHeader = new LinearLayout(this);
        settingsHeader.setGravity(Gravity.CENTER_VERTICAL);
        Button settingsBack = studio.button("Back to home", StudioUi.Action.SECONDARY);
        settingsBack.setContentDescription("Return to the stream home screen");
        settingsBack.setOnClickListener(v -> closeSettings());
        settingsHeader.addView(settingsBack,new LinearLayout.LayoutParams(-2,dp(48)));
        TextView setup = studio.text("Settings", 22, TEXT);
        studio.heading(setup);
        LinearLayout.LayoutParams headingSlot = new LinearLayout.LayoutParams(0,-2,1);
        headingSlot.setMarginStart(dp(12));
        settingsHeader.addView(setup,headingSlot);
        options.addView(settingsHeader);
        TextView setupHelp = studio.text("Choose your destination, camera and stream preferences before connecting. Credentials stay on this phone.", 13, SECONDARY);
        addSpaced(options,setupHelp,10);
        settingsStatus = studio.text("", 13, TEXT);
        settingsStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addSpaced(options,settingsStatus,6);
        StreamSafetyPreferences safety = StreamSafetyPreferences.read(getSharedPreferences("wired-ui",MODE_PRIVATE).getAll());
        destinationProfiles = DestinationProfile.offered(labAvailable);
        destination = spinner(destinationProfiles.stream().map(DestinationProfile::label).toArray(String[]::new));
        destination.setId(R.id.stream_destination);
        String prior = getSharedPreferences("wired-ui", MODE_PRIVATE).getString("platform","KICK");
        destination.setSelection(DestinationProfile.restoredIndex(destinationProfiles,prior));
        options.addView(section("DESTINATION"));
        options.addView(destination);
        platformNote = studio.text("", 12, SECONDARY);
        addSpaced(options, platformNote, 5);
        creatorSetup = button("Open creator setup");
        addSpaced(options, creatorSetup, 4);
        creatorSetup.setOnClickListener(v -> {
            if (sessionView.active() || !destinationReady()) return;
            String url = selectedDestination().dashboard();
            if (url != null) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (RuntimeException ignored) { put("Open the official platform dashboard in your browser."); }
            }
        });
        kickDraft = button(getString(R.string.kick_draft_action));
        kickDraft.setVisibility(View.GONE);
        addSpaced(options, kickDraft, 4);
        kickDraft.setOnClickListener(v -> {
            if (!sessionView.active() && mode() == StreamPolicy.Mode.KICK) {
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
        quickLab.setOnClickListener(v -> quickStartLab());
        saveDestination.setOnClickListener(v -> {
            if (!canEditDestination() || !destinationReady() || !DestinationVault.eligible(mode())) return;
            try { StreamPolicy.endpoint(mode(),server.getText().toString(),key.getText().toString(),labAvailable); }
            catch (IllegalArgumentException e) { put(e.getMessage()); return; }
            put(vault.save(mode(),server.getText().toString(),key.getText().toString(),labAvailable)
                ? "Destination saved securely on this phone." : "Could not save the destination. Streaming still works.");
        });
        forgetDestination.setOnClickListener(v -> {
            if (!canEditDestination() || !destinationReady() || !DestinationVault.eligible(mode())) return;
            final StreamPolicy.Mode selectedMode = mode();
            new AlertDialog.Builder(this).setTitle("Forget this destination?")
                .setMessage("Only the locally saved URL and key for this platform are removed. Your provider key is not reset.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Forget",(dialog,which) -> {
                    if (!canEditDestination() || !destinationReady() || mode() != selectedMode) return;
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
        quality = spinner(StreamPolicy.qualityLabels(selectedDestination().mode()));
        quality.setSelection(1);
        options.addView(section("VIDEO QUALITY"));
        options.addView(quality);
        adaptive = new CheckBox(this);
        adaptive.setText("Adaptive video bitrate (experimental)");
        adaptive.setTextSize(13);
        adaptive.setTextColor(TEXT);
        adaptive.setMinimumHeight(dp(48));
        adaptive.setChecked(safety.adaptiveBitrate());
        adaptive.setEnabled(true);
        adaptive.setOnCheckedChangeListener((v, checked) -> {
            if (!sessionView.active()) getSharedPreferences("wired-ui",MODE_PRIVATE).edit().putBoolean(StreamSafetyPreferences.ADAPTIVE,checked).apply();
        });
        options.addView(adaptive);
        addSpaced(options,studio.text("Off by default. Opt in to video-only adaptation from measured sender pressure. Constrained-link recovery is not fully qualified; the fixed preset is safer. Audio and frame rate stay unchanged.",12,SECONDARY),5);
        labAdaptive = new CheckBox(this);
        labAdaptive.setText("Adaptive bitrate and cadence (private lab experiment)");
        labAdaptive.setTextSize(13);
        labAdaptive.setTextColor(TEXT);
        labAdaptive.setMinimumHeight(dp(48));
        labAdaptive.setChecked(safety.labAdaptive());
        labAdaptive.setOnCheckedChangeListener((v, checked) -> {
            if (!sessionView.active()) getSharedPreferences("wired-ui",MODE_PRIVATE).edit().putBoolean(StreamSafetyPreferences.LAB_ADAPTIVE,checked).apply();
        });
        labAdaptive.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        options.addView(labAdaptive);
        if (labAvailable) addSpaced(options,studio.text("Private lab only. This separate experiment supersedes the normal video-only controller on the private receiver; never affects normal broadcasts.",12,SECONDARY),5);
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
        keepCameraRecovery.setChecked(safety.keepAlive());
        keepCameraRecovery.setOnCheckedChangeListener((v, checked) -> {
            if (!sessionView.active()) getSharedPreferences("wired-ui",MODE_PRIVATE).edit().putBoolean(StreamSafetyPreferences.KEEP_ALIVE,checked).apply();
            if (phoneFallback != null && !sessionView.active()) controls();
        });
        keepCameraRecovery.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        options.addView(keepCameraRecovery);
        if (labAvailable) addSpaced(options,studio.text("Supported engineering USB sessions retain the current broadcast on a reconnecting slate. Stop ends the session immediately.",12,SECONDARY),5);
        phoneFallback = new CheckBox(this);
        phoneFallback.setText(BuildConfig.WIRED_OWNER_PHONE_FALLBACK ? "Rear phone-camera fallback (experimental owner beta)" : "Phone-camera fallback (private test beta)");
        phoneFallback.setTextSize(13);
        phoneFallback.setTextColor(TEXT);
        phoneFallback.setMinimumHeight(dp(48));
        phoneFallback.setChecked(false);
        phoneFallback.setEnabled(false);
        phoneFallback.setVisibility(labAvailable ? View.VISIBLE : View.GONE);
        phoneFallback.setOnCheckedChangeListener((v, checked) -> { if (!sessionView.active()) controls(); });
        options.addView(phoneFallback);
        if(labAvailable)addSpaced(options,studio.text((BuildConfig.WIRED_OWNER_PHONE_FALLBACK ? "Experimental owner debug only. Off by default; verify privately first. " : "Off by default, only in Private Wi-Fi lab. ") + "When selected, the phone rear camera may send video after USB loss while the same foreground broadcast is active, even with Studio hidden. Stop ends it immediately.",12,SECONDARY),5);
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
        addSpaced(monitor,quickLab,4);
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
            .setMessage(sessionView.diagnostic() == null
                ? "Start a broadcast to collect a session summary. Nothing is uploaded or saved."
                : sessionView.diagnostic()
                    + "\n\nKept in this Studio screen only. Nothing is uploaded or saved.")
            .setPositiveButton("Close", null)
            .show());

        Button privacyPolicy = button(getString(R.string.privacy_policy_action));
        privacyPolicy.setId(R.id.privacy_policy);
        addSpaced(options, privacyPolicy, 4);
        privacyPolicy.setOnClickListener(v -> {
            if (sessionView.active()) { put("Stop the current session before opening the privacy policy."); return; }
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.privacy_policy_url)))); }
            catch (RuntimeException ignored) { put(getString(R.string.privacy_policy_open_failed)); }
        });

        Button openSourceNotices = button("Open-source notices");
        openSourceNotices.setId(R.id.open_source_notices);
        addSpaced(options,openSourceNotices,4);
        openSourceNotices.setOnClickListener(v -> {
            if (sessionView.active()) { put("Stop the current session before opening notices."); return; }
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
            @Override public void surfaceCreated(SurfaceHolder h) { attachSessionPreview(); }
            @Override public void surfaceChanged(SurfaceHolder h,int fmt,int w,int height) { attachSessionPreview(); }
            @Override public void surfaceDestroyed(SurfaceHolder h) { if(streamService!=null)streamService.session().detachPreview(previewOwner); }
        });
        destination.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id) {
                if (position == destination.getSelectedItemPosition()) applyDestinationSelection();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        outputOrientation.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (!sessionView.active() && sessionView.output() == null && preview != null && preview.getParent() instanceof View slot) {
                    slot.requestLayout();
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        sourcePicker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (!sessionView.active() && !pendingStart) put(sourceInstruction());
                controls();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        pattern.setOnCheckedChangeListener((view, checked) -> controls());
        setContentView(root);
        applyDestinationSelection();
        configureWorkspace();
        put(sourceInstruction());
        controls();
    }

    private boolean portraitWorkspace() {
        return getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE;
    }

    private boolean hasChatDock() {
        return DestinationProfile.hasDock(mode(),youtube != null);
    }

    private boolean chatVisible() {
        return chat != null && destination != null && hasChatDock() && !showSetup &&
            (mode() == StreamPolicy.Mode.YOUTUBE ? showYouTubeChat : showChat);
    }

    private void configureWorkspace() {
        if (chat == null || destination == null || settings == null) return;
        boolean portrait = portraitWorkspace(), visible = chatVisible();
        boolean kick = mode() == StreamPolicy.Mode.KICK;
        boolean hasDock = hasChatDock();
        View dock = hasDock && !kick ? youtube : chat;
        // Changing a SurfaceView's dimensions can disturb the encoder. The layout
        // is configured only while no engine owns it. During a session Show chat
        // updates the content of an already reserved dock, not any parent/size.
        if (!sessionView.active() || forcePreviewLayout) {
            // Settings is a distinct idle-only screen. The monitor stays in the
            // same parent; hiding it is allowed only before any engine owns it.
            workspace.setOrientation(LinearLayout.VERTICAL);
            monitor.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1f));
            boolean settingsVisible = StudioHomePolicy.settingsVisible(showSetup,sessionView.active());
            monitor.setVisibility(settingsVisible ? View.GONE : View.VISIBLE);
            settings.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1f));
            settings.setVisibility(settingsVisible ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams bodySlot = new LinearLayout.LayoutParams(-1,0,1f);
            bodySlot.topMargin = dp(7);
            bodySlot.bottomMargin = dp(7);
            monitorBody.setLayoutParams(bodySlot);

            boolean sideBySide = hasDock && !portrait;
            monitorBody.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            if (sideBySide) {
                previewFrame.setLayoutParams(new LinearLayout.LayoutParams(0,-1,1));
                LinearLayout.LayoutParams chatSlot = new LinearLayout.LayoutParams(0,-1,2.1f);
                chatSlot.setMarginStart(dp(8));
                dock.setLayoutParams(chatSlot);
            } else if (portrait && hasDock) {
                // Fixed portrait monitor slot even when chat is hidden. The
                // SurfaceView never changes size when the chat changes visibility.
                int screenDp = getResources().getConfiguration().screenHeightDp;
                int previewDp = Math.max(90,Math.min(132,screenDp / 6));
                previewFrame.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(previewDp)));
                LinearLayout.LayoutParams chatSlot = new LinearLayout.LayoutParams(-1,0,1);
                chatSlot.topMargin = dp(8);
                dock.setLayoutParams(chatSlot);
            } else previewFrame.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));
            chat.setVisibility(kick && !showSetup ? View.VISIBLE : View.GONE);
            if (youtube != null) youtube.setVisibility(hasDock && !kick && !showSetup ? View.VISIBLE : View.GONE);
        }
        boolean dockAvailable = dock.getVisibility() == View.VISIBLE;
        boolean reading = visible && dockAvailable && workspaceResumed;
        chat.enabled(reading && kick);
        if (youtube != null) youtube.enabled(reading && !kick);
        chatToggle.setVisibility(hasDock ? View.VISIBLE : View.GONE);
        chatToggle.setEnabled(!sessionView.active() || dockAvailable);
        chatToggle.setText(visible && dockAvailable ? "Hide chat" : "Show chat");
        chatToggle.setContentDescription((visible && dockAvailable ? "Hide " : "Show ") + (kick ? "Kick chat" : "YouTube chat"));
        setupToggle.setEnabled(StudioHomePolicy.canOpenSettings(sessionView.active(),pendingStart));
        setupToggle.setText(sessionView.active() ? "Settings locked" : "Settings");
        setupToggle.setContentDescription(sessionView.active() ? "Stop before changing stream setup" : "Open stream settings");
        syncSettingsBack();
    }

    private void syncSettingsBack() {
        settingsBack.setEnabled(StudioHomePolicy.interceptsBack(workspaceResumed,showSetup,sessionView.active()));
    }

    private void closeSettings() {
        if (sessionView.active()) return;
        View focus = getCurrentFocus();
        if (focus != null) {
            android.view.inputmethod.InputMethodManager keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(focus.getWindowToken(),0);
            focus.clearFocus();
        }
        showSetup = false;
        configureWorkspace();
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
        if(code==NOTIFY_PERMISSION){put(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
            ?"Notifications enabled. Tap Go Live when ready.":"Broadcast requires the persistent Stop notification. Enable notifications in Android settings.");return;}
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
        if (code != PICK_GRAPHIC || result != RESULT_OK || data == null || data.getData() == null || sessionView.active()) return;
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

    private DestinationProfile selectedDestination() {
        int index = destination.getSelectedItemPosition();
        // A Spinner can briefly have no selected item while attaching. Presentation
        // may show the first profile, but destinationReady rejects any send or save.
        return DestinationProfile.selected(destinationProfiles,index<0 ? 0 : index);
    }

    private StreamPolicy.Mode mode() {
        if(sessionView.activeMode()!=null && (sessionView.state()==StreamSession.State.CONNECTING || sessionView.state()==StreamSession.State.PUBLISHING))return sessionView.activeMode();
        return selectedDestination().mode();
    }

    private boolean destinationReady() {
        int index = destination.getSelectedItemPosition();
        return index >= 0 && index < destinationProfiles.size() && loadedDestination != null
            && loadedDestination == DestinationProfile.selected(destinationProfiles,index).mode();
    }

    private void applyDestinationSelection() {
        if (creatorSetup == null || !canEditDestination() || destination.getSelectedItemPosition()<0) return;
        DestinationProfile profile = selectedDestination();
        StreamPolicy.Mode selected = profile.mode();
        if (loadedDestination == selected) return; // layout callbacks must not discard an edited key
        int preset = quality.getSelectedItemPosition();
        studio.setChoices(quality, StreamPolicy.qualityLabels(selected));
        quality.setSelection(preset < 0 ? 1 : preset);
        loadedDestination = null;
        platformNote.setText(profile.note());
        if (selected == StreamPolicy.Mode.YOUTUBE && youtube != null)
            platformNote.append(" For read-only chat, choose Video in Studio and connect with Google.");
        if (selected == StreamPolicy.Mode.KICK) platformNote.setText(getString(R.string.kick_draft_platform_note) + " Public Kick chat is read-only in Studio.");
        creatorSetup.setVisibility(profile.dashboard() != null ? View.VISIBLE : View.GONE);
        creatorSetup.setText(profile.dashboard() == null ? "Open creator setup" : "Open " + profile.label().replace(" · experimental","") + " dashboard");
        kickDraft.setVisibility(selected == StreamPolicy.Mode.KICK ? View.VISIBLE : View.GONE);
        server.setHint(profile.serverHint());
        // Clear both fields before loading the exact selected provider's envelope.
        server.setText(""); key.setText("");
        if (DestinationVault.eligible(selected))
            getSharedPreferences("wired-ui",MODE_PRIVATE).edit().putString("platform",selected.name()).apply();
        DestinationVault.Destination saved = vault.load(selected,labAvailable);
        LabDefaults defaults = selected == StreamPolicy.Mode.LAB
            ? LabDefaults.validated(labAvailable,BuildConfig.WIRED_LAB_SERVER,BuildConfig.WIRED_LAB_KEY) : null;
        server.setText(defaults != null ? defaults.server() : saved == null ? "" : saved.server());
        key.setText(defaults != null ? defaults.key() : saved == null ? "" : saved.key());
        loadedDestination = selected;
        quickLab.setVisibility(labAvailable && selected == StreamPolicy.Mode.LAB ? View.VISIBLE : View.GONE);
        if (selected != StreamPolicy.Mode.LAB) pendingLabStart = false;
        saveDestination.setVisibility(DestinationVault.eligible(selected) ? View.VISIBLE : View.GONE);
        forgetDestination.setVisibility(DestinationVault.eligible(selected) ? View.VISIBLE : View.GONE);
        if (sessionView.active() && (sessionView.state() == StreamSession.State.PREVIEW || sessionView.state() == StreamSession.State.READY)) updatePreviewStats();
        updateDeviceStatus();
        configureWorkspace();
        controls();
    }

    private void put(String message) {
        if (!message.contentEquals(headline.getText())) {
            headline.setText(message);
            headline.setContentDescription(message);
        }
        if (settingsStatus != null && !message.contentEquals(settingsStatus.getText())) settingsStatus.setText(message);
    }

    private void renderMonitorBadge() {
        switch (sessionView.state()) {
            case IDLE -> studio.pill(monitorBadge, "STANDBY", SECONDARY, CONTROL);
            case PREVIEW -> studio.pill(monitorBadge, "PREPARING", AMBER, AMBER_SHADE);
            case READY -> studio.pill(monitorBadge, "PREVIEW", MINT, MINT_SHADE);
            case CONNECTING -> studio.pill(monitorBadge, "CONNECTING", AMBER, AMBER_SHADE);
            case PUBLISHING -> {
                if (sessionView.videoStatus() == LiveHealth.VideoStatus.STALE)
                    studio.pill(monitorBadge,getString(R.string.network_badge_video_stale),AMBER,AMBER_SHADE);
                else if (sessionView.phoneFallbackActive())
                    studio.pill(monitorBadge, "PHONE FALLBACK", AMBER, AMBER_SHADE);
                else if (sessionView.cameraHolding())
                    studio.pill(monitorBadge, "CAMERA RECONNECT", AMBER, AMBER_SHADE);
                else if (sessionView.pressure() == NetworkPressureMonitor.Status.AUDIO_DROPS)
                    studio.pill(monitorBadge,getString(R.string.network_badge_audio_drops),AMBER,AMBER_SHADE);
                else if (sessionView.pressure() == NetworkPressureMonitor.Status.CONGESTED)
                    studio.pill(monitorBadge,getString(R.string.network_badge_pressure),AMBER,AMBER_SHADE);
                else if (sessionView.videoStatus() == LiveHealth.VideoStatus.RECENT) studio.pill(monitorBadge, mode() == StreamPolicy.Mode.LAB ? "LAB FEED" : "SENDING", MINT, MINT_SHADE);
                else studio.pill(monitorBadge, "INGEST READY", AMBER, AMBER_SHADE);
            }
            case STOPPED -> studio.pill(monitorBadge, "STOPPED", SECONDARY, CONTROL);
        }
    }
    private boolean canEditDestination() {
        return sessionView.state() != StreamSession.State.CONNECTING && sessionView.state() != StreamSession.State.PUBLISHING;
    }
    private void updatePreviewStats() {
        stats.setText(sessionView.synthetic() && mode() != StreamPolicy.Mode.LAB
            ? "Synthetic preview: select Private Wi-Fi lab to publish."
            : "Preview only · " + displayedOutput().resolutionLabel() + ". Nothing is being sent.");
        stats.setContentDescription(stats.getText());
    }
    private void controls() {
        renderMonitorBadge();
        boolean idle = !sessionView.active();
        connect.setEnabled(streamService!=null && idle && !pendingStart);
        setupToggle.setEnabled(StudioHomePolicy.canOpenSettings(!idle,pendingStart));
        checkUsb.setEnabled(idle && sourceChoice() == StreamSourceChoice.USB);
        checkUsb.setVisibility(sourceChoice() == StreamSourceChoice.USB ? View.VISIBLE : View.GONE);
        sourcePicker.setEnabled(idle && !pendingStart);
        outputOrientation.setEnabled(idle && !pendingStart);
        creatorSetup.setEnabled(idle);
        kickDraft.setEnabled(idle);
        boolean editable = canEditDestination();
        saveDestination.setEnabled(editable && destinationReady());
        forgetDestination.setEnabled(editable && destinationReady());
        go.setEnabled(destinationReady() && sessionView.state() == StreamSession.State.READY && (!sessionView.synthetic() || mode() == StreamPolicy.Mode.LAB));
        quickLab.setEnabled(streamService!=null && labAvailable && mode() == StreamPolicy.Mode.LAB && ((idle && !pendingStart) || sessionView.state() == StreamSession.State.READY));
        stop.setEnabled(!idle);
        quality.setEnabled(idle);
        adaptive.setEnabled(idle);
        labAdaptive.setEnabled(idle && labAvailable && mode() == StreamPolicy.Mode.LAB);
        overlay.setEnabled(idle);
        pickOverlay.setEnabled(idle);
        destination.setEnabled(editable);
        pattern.setEnabled(idle);
        boolean wiredRecovery = labAvailable && sourceChoice() == StreamSourceChoice.USB && !pattern.isChecked();
        keepCameraRecovery.setEnabled(idle && wiredRecovery);
        keepCameraRecovery.setVisibility(wiredRecovery ? View.VISIBLE : View.GONE);
        boolean phoneBeta = idle && wiredRecovery && PhoneFallbackBetaPolicy.allowedDestination(BuildConfig.WIRED_OWNER_PHONE_FALLBACK,mode()) && PhoneFallbackBetaPolicy.canOffer(labAvailable,BuildConfig.WIRED_OWNER_PHONE_FALLBACK,mode(),sourceChoice(),pattern.isChecked(),keepCameraRecovery.isChecked(),
            PhoneCameraSource.available(this,StreamSourceChoice.PHONE_BACK),android.os.Build.VERSION.SDK_INT);
        if(phoneFallback!=null){phoneFallback.setEnabled(idle && !pendingStart && phoneBeta);
            if(idle && !phoneBeta && phoneFallback.isChecked()) phoneFallback.setChecked(false);}
        if (recoveryMicButton != null) {
            recoveryMicButton.setVisibility(sessionView.micAvailable() ? View.VISIBLE : View.INVISIBLE);
            recoveryMicButton.setEnabled(sessionView.micAvailable() && sessionView.state() == StreamSession.State.PUBLISHING);
            if (sessionView.micAvailable()) recoveryMicButton.setText(sessionView.micMuted() ? "Resume microphone" : "Mute microphone");
        }
        server.setEnabled(editable);
        key.setEnabled(editable);
        updateReliefControl();
        reduceBitrate.setVisibility(sessionView.state() == StreamSession.State.PUBLISHING ? View.VISIBLE : View.INVISIBLE);
    }

    private void quickStartLab() {
        if (!labAvailable || !destinationReady() || mode() != StreamPolicy.Mode.LAB || (sessionView.active() && sessionView.state() != StreamSession.State.READY)) return;
        try { StreamPolicy.endpoint(StreamPolicy.Mode.LAB,server.getText().toString(),key.getText().toString(),labAvailable); }
        catch (IllegalArgumentException e) { put(e.getMessage()); return; }
        if (sessionView.state() == StreamSession.State.READY) { requestStart(); return; }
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
    private StreamPolicy.Output displayedOutput() { return sessionView.output() != null ? sessionView.output() : selectedOutput(); }

    private void prepare() {
        if (streamService == null || sessionView.active()) { pendingLabStart = false; return; }
        if (showSetup || !preview.getHolder().getSurface().isValid() || preview.getWidth() <= 0 || preview.getHeight() <= 0) {
            pendingLabStart = false; put("Wait for the home preview to appear, then tap Connect source."); return;
        }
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
        final StreamPolicy.Output output=selectedOutput();
        final boolean recover=selectedSource==StreamSourceChoice.USB && CameraRecovery.canArm(labAvailable,synthetic,keepCameraRecovery.isChecked());
        Bitmap graphic=overlayMode==0?null:overlayMode==1?brandMark():chosenImage.copy(Bitmap.Config.ARGB_8888,false);
        streamService.session().prepare(new StreamSession.Config(selectedSource,synthetic,recover,
            recover && labAvailable && PhoneFallbackBetaPolicy.allowedDestination(BuildConfig.WIRED_OWNER_PHONE_FALLBACK,mode()) && phoneFallback.isChecked(),output,
            StreamPolicy.bitrate(mode(),quality.getSelectedItemPosition()),graphic),previewOwner,preview.getHolder().getSurface(),preview.getWidth(),preview.getHeight());
    }

    /** Route the existing AudioRecord, not the encoder/stream. USB enumeration may lag video. */

    private void toggleRecoveryMicrophone() { if(streamService!=null)streamService.session().toggleRecoveryMicrophone(); }

    private void requestStart() {
        if (sessionView.state() != StreamSession.State.READY || !sessionView.active()) return;
        if (!destinationReady()) { put("Choose a destination and wait for its settings to load."); return; }
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            put("Allow notifications for the persistent broadcast Stop control, then tap Go Live again.");
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFY_PERMISSION);return;
        }
        if(streamService==null || !streamService.session().canLaunch(sessionView.generation())) { put("Wait for an actual camera preview before starting."); return; }
        final StreamPolicy.Mode m = mode();
        if (sessionView.synthetic() && m != StreamPolicy.Mode.LAB) {
            put("Synthetic video may only be sent to the Private Wi-Fi lab."); return;
        }
        final String selectedServer = server.getText().toString();
        final String selectedKey = key.getText().toString();
        final String path;
        try { path = StreamPolicy.endpoint(m, selectedServer,selectedKey,labAvailable); }
        catch (IllegalArgumentException error) { put(error.getMessage()); return; }
        final int g = sessionView.generation();
        final boolean phoneConsentRequested=streamService.session().phoneFallbackRequested();
        if(phoneConsentRequested && !PhoneFallbackBetaPolicy.allowedDestination(BuildConfig.WIRED_OWNER_PHONE_FALLBACK,m)){
            put("Phone fallback is restricted to the selected private test. Stop and reconnect before changing destination.");return;
        }
        if (m == StreamPolicy.Mode.LAB) {
            if (!phoneConsentRequested) { launch(g,path,false); return; }
            new AlertDialog.Builder(this).setTitle("Enable rear phone camera in this private test?")
                .setMessage("If the wired camera disconnects during this broadcast, the rear phone camera may automatically send video, including while Studio is in the background. The persistent notification identifies this permission. Stop ends all camera use. No permission prompt opens in the background.")
                .setNegativeButton("Cancel",null).setPositiveButton("Start private test",(d,w) -> {
                    if(g==sessionView.generation() && mode()==StreamPolicy.Mode.LAB && activityResumed
                        && selectedServer.equals(server.getText().toString()) && selectedKey.equals(key.getText().toString())) launch(g,path,true);
                }).show(); return;
        }
        new AlertDialog.Builder(this).setTitle(m == StreamPolicy.Mode.TIKTOK ? "Start experimental TikTok LIVE?" : "Start " + selectedDestination().label() + " broadcast?")
            .setMessage((m == StreamPolicy.Mode.TIKTOK ? "Only continue if the official LIVE Center grants your account external encoder access. This sends video and microphone audio to your channel; TikTok may make it public immediately. Destination support for the selected output is not independently verified." : getString(R.string.broadcast_privacy_confirmation))
                + (m == StreamPolicy.Mode.YOUTUBE || m == StreamPolicy.Mode.TWITCH ? "\n\nThis sends to the selected secure dashboard ingest. Verify account eligibility and actual playback in the provider; Studio cannot verify public viewing or chat." : "")
                + "\n\nOutput: " + displayedOutput().resolutionLabel() + ". Stop before changing orientation."
                + (!sessionView.recover() ? "" : "\n\nExperimental recovery keeps the existing broadcast and microphone running on a reconnecting slate for up to 20 minutes. Use Mute microphone or Stop at any time. The USB camera microphone is preferred when available; the phone microphone is the fallback during recovery. Android controls the actual input route.")
                + (!phoneConsentRequested ? "" : "\n\nEXPERIMENTAL OWNER PHONE CAMERA: If the USB camera disconnects, the rear phone camera may automatically send your surroundings to this destination, including while Studio is hidden or the screen is locked. Orientation and camera switching are not yet physically qualified. Verify in the private receiver first. The persistent notification identifies fallback; Stop ends all camera use. Continue only if you consent to this rear-camera broadcast."))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Start broadcast",(dialog,which) -> {
                if (g != sessionView.generation() || sessionView.state() != StreamSession.State.READY || !destinationReady() || mode() != m
                    || sessionView.synthetic() || !selectedServer.equals(server.getText().toString())
                    || !selectedKey.equals(key.getText().toString())) return;
                // The explicit start also opts into the owner's requested local destination recall.
                vault.save(m,selectedServer,selectedKey,labAvailable);
                launch(g,path,phoneConsentRequested);
            }).show();
    }
    private void launch(int g,String path,boolean phoneFallbackConfirmed) {
        if(streamService==null || !activityResumed) { put("Return to the visible Studio before starting."); return; }
        streamService.launchVisible(g,path,mode(),adaptive.isChecked(),labAvailable && mode()==StreamPolicy.Mode.LAB && labAdaptive.isChecked(),phoneFallbackConfirmed);
    }

    private int reliefTarget() { return sessionView.reliefTarget(); }
    private void updateReliefControl() {
        if (reduceBitrate == null) return;
        int target = reliefTarget();
        if (reduceBitrate.isEnabled() != (target > 0)) reduceBitrate.setEnabled(target > 0);
        String label = target > 0 ? getString(R.string.network_reduce_to,target / 1000)
            : getString(R.string.network_reduce_video_bitrate);
        if (!label.contentEquals(reduceBitrate.getText())) reduceBitrate.setText(label);
    }
    private void lowerVideoBitrate() { if(streamService!=null)streamService.session().lowerVideoBitrate(); }
    private void reset(String message) { if (streamService != null) streamService.session().reset(message); else put(message); }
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

    private void attachSessionPreview() {
        if(streamService!=null && workspaceResumed && preview.getHolder().getSurface().isValid())
            streamService.session().attachPreview(previewOwner,preview.getHolder().getSurface(),preview.getWidth(),preview.getHeight());
    }
    private void onSessionView(StreamSession.View next) {
        StreamSession.View old=sessionView; sessionView=next;
        var feedback=fallbackFeedback.update(new FallbackFeedback.Snapshot(next.generation(),
            next.state()==StreamSession.State.PUBLISHING,next.cameraHolding(),next.phoneFallbackActive()),
            activityResumed && workspaceResumed);
        if(feedback!=FallbackFeedback.Event.NONE && fallbackFeedbackBanner!=null){
            fallbackFeedbackBanner.setText(switch(feedback){
                case RECONNECTING -> "USB camera reconnecting • same broadcast";
                case PHONE_PRESENTED -> "Rear phone camera active • same broadcast";
                case USB_RESTORED -> "USB camera restored • same broadcast";
                default -> "";
            });
            fallbackFeedbackBanner.setVisibility(View.VISIBLE);
            ui.removeCallbacks(clearFallbackFeedback);ui.postDelayed(clearFallbackFeedback,3500);
        }
        if(next.state()!=StreamSession.State.PUBLISHING){ui.removeCallbacks(clearFallbackFeedback);clearFallbackFeedback.run();}
        if(next.state()==StreamSession.State.STOPPED && old.active()) {
            pendingStart=pendingLabStart=false; pendingSourceChoice=null;showChat=showYouTubeChat=false;showSetup=false;
            if(phoneFallback!=null)phoneFallback.setChecked(false);
            if(chat!=null)chat.enabled(false);
        }
        if(!next.message().isEmpty())put(next.message());
        if(next.state()==StreamSession.State.PUBLISHING && !next.monitorSummary().isEmpty()){
            if(!next.monitorSummary().contentEquals(stats.getText()))stats.setText(next.monitorSummary());
            // Expand terse screen labels into full accessible descriptions.
            stats.setContentDescription(next.monitorSummary()
                .replace("V drops","video packets dropped").replace("A drops","audio packets dropped"));
        }else if(next.state()==StreamSession.State.STOPPED || next.state()==StreamSession.State.CONNECTING){
            stats.setText("");stats.setContentDescription("");
        }
        configureWorkspace();controls();
        if(old.state()!=StreamSession.State.READY && next.state()==StreamSession.State.READY && pendingLabStart && workspaceResumed) {
            pendingLabStart=false;ui.post(() -> { if(workspaceResumed && mode()==StreamPolicy.Mode.LAB)requestStart(); });
        }
        if(preview.getParent() instanceof View slot && old.output()!=next.output())slot.requestLayout();
    }
    private final android.content.ServiceConnection streamConnection=new android.content.ServiceConnection() {
        @Override public void onServiceConnected(android.content.ComponentName name,android.os.IBinder binder) {
            if(!workspaceResumed)return;
            streamService=((StreamForegroundService.LocalBinder)binder).service();
            forcePreviewLayout=true;
            if(streamService.session().activeBroadcast()) showSetup=false;
            fallbackFeedback.reset();
            streamService.attachListener(sessionListener);
            streamService.session().visible(activityResumed);
            forcePreviewLayout=false;
            attachSessionPreview();
        }
        @Override public void onServiceDisconnected(android.content.ComponentName name) {streamService=null;onSessionView(StreamSession.View.idle());}
    };
    @Override protected void onStart() {
        super.onStart();workspaceResumed=true;configureWorkspace();
        serviceBound=bindService(new Intent(this,StreamForegroundService.class),streamConnection,BIND_AUTO_CREATE);
        ui.removeCallbacks(pollDeviceStatus);pollDeviceStatus.run();
    }
    @Override protected void onResume(){super.onResume();activityResumed=true;if(streamService!=null)streamService.session().visible(true);}
    @Override protected void onPause(){activityResumed=false;ui.removeCallbacks(clearFallbackFeedback);clearFallbackFeedback.run();if(streamService!=null)streamService.session().visible(false);super.onPause();}
    @Override protected void onStop() {
        workspaceResumed=false;syncSettingsBack();if(chat!=null)chat.enabled(false);
        if(youtube!=null)youtube.enabled(false);
        ui.removeCallbacks(pollDeviceStatus);pendingLabStart=false;
        if(streamService!=null){streamService.detachListener(sessionListener);streamService.session().detachPreview(previewOwner);streamService=null;}
        if(serviceBound){unbindService(streamConnection);serviceBound=false;}
        super.onStop();
    }
}
