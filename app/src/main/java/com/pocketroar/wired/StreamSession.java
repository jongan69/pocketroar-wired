package com.pocketroar.wired;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.pedro.common.ConnectChecker;
import com.pedro.common.StreamingStatsReport;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.video.VideoSource;
import com.pedro.library.rtmp.RtmpStream;
import com.pedro.encoder.input.gl.render.filters.object.ImageFilterRender;

/** Main-looper session controller. Owned exclusively by the bound/started service;
 * no Activity, View or persistent destination credentials are retained. */
final class StreamSession {
    enum State { IDLE, PREVIEW, READY, CONNECTING, PUBLISHING, STOPPED }
    record View(State state,int generation,boolean active,StreamPolicy.Output output,
                boolean synthetic,boolean recover,boolean cameraHolding,boolean phoneFallbackActive,NetworkPressureMonitor.Status pressure,
                LiveHealth.VideoStatus videoStatus,boolean micAvailable,boolean micMuted,int reliefTarget,
                String message,String metrics,String monitorSummary,String diagnostic,StreamPolicy.Mode activeMode) {
        static View idle() { return new View(State.IDLE,0,false,null,false,false,false,false,NetworkPressureMonitor.Status.UNKNOWN,LiveHealth.VideoStatus.WAITING,false,false,0,"","","",null,null); }
    }
    record Config(StreamSourceChoice source, boolean synthetic, boolean recover, boolean phoneFallback, StreamPolicy.Output output,
                  int bitrate, Bitmap graphic) {}
    interface Owner { void changed(View view); void ended(); }
    private final Context context;
    private final Owner owner;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private State state=State.IDLE;
    private int generation=0;
    private RtmpStream engine;
    private boolean previewAttached,visible;
    private final PreviewOwnership previewOwnership=new PreviewOwnership();
    private StreamSourceChoice activeSource;
    private StreamPolicy.Mode activeMode;
    private StreamPolicy.Output activeOutput;
    private boolean activeRecoveryOptIn, activeSynthetic, everSent;
    private CameraInputSource actualCamera;
    private PhoneCameraSource phoneCamera;
    private StableCameraCompositor cameraBridge;
    private CameraRecovery cameraRecovery;
    private boolean activePhoneFallbackRequested, phoneFallbackPresented;
    private PhoneFallbackOpenPermit phoneFallbackPermit;
    private PhoneFallbackCoordinator phoneFallbackCoordinator;
    private long fallbackUsbToken, fallbackEpochFloor;
    private CameraRecovery.Identity fallbackUsbAttachment;
    private MicrophoneSource recoveryMic;
    private RecoveryMicrophoneRoute recoveryMicRoute;
    private AudioManager recoveryAudioManager;
    private AudioDeviceCallback recoveryAudioCallback;
    private AdaptiveVideoBitrate controller;
    private PublicAdaptiveVideoBitrate publicAbr;
    private AdaptiveFramePressure framePressure;
    private NetworkPressureMonitor networkPressure;
    private SessionDiagnostics sessionDiagnostics;
    private DeviceReadiness.Snapshot lastDeviceSnapshot;
    private long queueStatsAt=-1, queueBytes, reportedBitrate, lastVideoPackets,lastVideoAt;
    private int requestedFps,configuredBitrate,requestedBitrate;
    private String message="", metrics="";
    private final LiveHealth liveHealth=new LiveHealth();
    private String monitorSummary="";
    StreamSession(Context context, Owner owner) { this.context=context; this.owner=owner; }
    View view() {
        long now=android.os.SystemClock.elapsedRealtime();
        return new View(state,generation,engine!=null,activeOutput,activeSynthetic,activeRecoveryOptIn,
            cameraRecovery!=null && cameraRecovery.holding(),phoneFallbackPresented,networkPressure==null ? NetworkPressureMonitor.Status.UNKNOWN : networkPressure.status(),
            state==State.PUBLISHING ? LiveHealth.videoStatus(everSent,lastVideoAt,now) : LiveHealth.VideoStatus.WAITING,
            recoveryMic!=null,recoveryMic!=null && recoveryMic.isMuted(),reliefTarget(),message,metrics,monitorSummary,
            sessionDiagnostics==null ? null : sessionDiagnostics.describe(now),activeMode);
    }
    void device(DeviceReadiness.Snapshot snapshot) { lastDeviceSnapshot=snapshot; if(sessionDiagnostics!=null)sessionDiagnostics.device(snapshot); }
    void visible(boolean value){visible=value;if(phoneFallbackPermit!=null)phoneFallbackPermit.visible(value);}
    boolean phoneFallbackRequested(){return activePhoneFallbackRequested;}
    boolean visibleForLaunch(){return visible;}
    boolean phoneFallbackArmed(){return phoneFallbackPermit!=null && phoneFallbackPermit.getAsBoolean();}
    boolean phoneFallbackPresented(){return phoneFallbackPresented;}
    boolean armPhoneFallbackAfterVisibleForeground(boolean actualCameraType){
        if(!activePhoneFallbackRequested || !visible || !actualCameraType || state!=State.READY) return false;
        phoneFallbackPermit=new PhoneFallbackOpenPermit(true);
        phoneFallbackPermit.visible(true);phoneFallbackPermit.foregroundCameraType(true);
        return phoneFallbackPermit.getAsBoolean();
    }
    boolean activeBroadcast() { return state==State.CONNECTING || state==State.PUBLISHING; }
    StreamSourceChoice activeSource() { return activeSource; }
    boolean synthetic() { return activeSynthetic; }
    boolean canLaunch(int g) {
        return g==generation && engine!=null && state==State.READY &&
            (cameraBridge==null || cameraBridge.cameraAvailable()) && (actualCamera==null || actualCamera.readyNow());
    }
    private boolean missingPermission() { return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED; }
    private <T> T getSystemService(Class<T> type) { return context.getSystemService(type); }
    private String getString(int id, Object... args) { return context.getString(id,args); }
    private StreamPolicy.Mode mode() { return activeMode; }
    private void put(String value) { message=value; controls(); }
    private void event(SessionDiagnostics.Event value) {
        if(activeBroadcast() && sessionDiagnostics!=null)
            sessionDiagnostics.event(android.os.SystemClock.elapsedRealtime(),value);
    }
    private void controls() { owner.changed(view()); }
    private void renderMonitorBadge() { controls(); }
    private void updateReliefControl() { controls(); }

    void attachPreview(Object token,android.view.Surface surface,int width,int height) {
        if (engine==null || token==null || surface==null || !surface.isValid()) return;
        if(previewAttached && previewOwnership.isOwner(token)) {engine.getGlInterface().setPreviewResolution(Math.max(1,width),Math.max(1,height));return;}
        if(previewAttached){
            if(!activeBroadcast() || !engine.isStreaming()){reset("Preview owner changed before broadcasting. Connect again.");return;}
            try{engine.stopPreview(false);}catch(RuntimeException e){reset("Could not safely switch preview monitor.");return;}
            previewAttached=false;previewOwnership.clear();
        }
        try { engine.startPreview(surface,Math.max(1,width),Math.max(1,height)); previewAttached=true;previewOwnership.attach(token); }
        catch (RuntimeException ignored) { if(!activeBroadcast()) reset("Could not attach preview."); }
    }
    void detachPreview(Object token) {
        if (engine==null || !previewAttached || !previewOwnership.detach(token)) return;
        if (!activeBroadcast() || !engine.isStreaming()) { reset("Preview closed before broadcasting. Connect again."); return; }
        // Pinned RootEncoder2.8.2: stopPreview(false) while streaming ONLY detaches
        // monitor; it keeps VideoSource/GL/encoder active. Never release on Home.
        previewAttached=false;
        try { engine.stopPreview(false); } catch (RuntimeException ignored) { reset("Could not safely detach preview. Stream stopped."); }
    }
    void prepare(Config config,Object previewToken,android.view.Surface surface,int monitorWidth,int monitorHeight) {
        if(engine!=null || surface==null || !surface.isValid() || missingPermission()) return;
        final int g=++generation;
        activeSynthetic=config.synthetic(); activeSource=config.source(); activeOutput=config.output(); activeRecoveryOptIn=config.recover();
        activePhoneFallbackRequested=config.phoneFallback() && config.recover() && !config.synthetic() &&
            config.source()==StreamSourceChoice.USB && BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE && android.os.Build.VERSION.SDK_INT>=30;
        final StreamSourceChoice selectedSource=activeSource; final StreamPolicy.Output output=activeOutput;
        final boolean synthetic=activeSynthetic, recover=activeRecoveryOptIn;
        final boolean wiredBridge=!synthetic && selectedSource==StreamSourceChoice.USB && (recover || output.portrait());
        try {
            MicrophoneSource audio=new MicrophoneSource(); VideoSource source;
            if(wiredBridge) {
                cameraRecovery=new CameraRecovery(android.os.SystemClock.elapsedRealtime()); recoveryMic=audio;
                source=cameraBridge=createCameraBridge(g,recover,output);
            } else if(synthetic) {
                audio.mute(); source=new PatternSource(() -> ui.post(() -> ready(g,"Synthetic source ready (lab only).")),output);
            } else if(selectedSource.phone()) {
                source=actualCamera=phoneCamera=new PhoneCameraSource(context,ui,new CameraInputSource.Observer() {
                    public void waiting(String m){if(generation==g)put(m);} public void ready(String m){StreamSession.this.ready(g,m);}
                    public void lost(String m){if(generation==g){event(SessionDiagnostics.Event.SOURCE_LOST);reset(m+" Connect again to restart.");}}
                },selectedSource,output);
            } else {
                source=actualCamera=new UsbCameraSource(context,ui,new CameraInputSource.Observer() {
                    public void waiting(String m){if(generation==g)put(m);} public void ready(String m){StreamSession.this.ready(g,m);}
                    public void lost(String m){if(generation==g){event(SessionDiagnostics.Event.SOURCE_LOST);reset(m+" Connect again to restart.");}}
                });
            }
            RtmpStream s=new RtmpStream(context,checker(g),source,audio); engine=s;
            s.setVideoCodec(VideoCodec.H264); s.getStreamClient().setLogs(false); s.getStreamClient().setTlsHostVerification(true); s.getStreamClient().setReTries(0);
            configuredBitrate=config.bitrate();
            if(!s.prepareVideo(StreamPolicy.WIDTH,StreamPolicy.HEIGHT,configuredBitrate,StreamPolicy.FPS,StreamPolicy.KEYFRAME_SECONDS,output.rotation()) ||
                    !s.prepareAudio(StreamPolicy.MIC_HZ,true,StreamPolicy.MIC_BITS)) { reset("This device did not accept the selected video or audio mode."); return; }
            if(wiredBridge){startRecoveryMicrophoneRouting(g); refreshRecoveryMicrophone(false);}
            state=State.PREVIEW; put(synthetic ? "Starting private lab pattern…" : selectedSource.phone()?"Waiting for moving phone camera images…":"Waiting for a real USB camera frame…");
            attachPreview(previewToken,surface,monitorWidth,monitorHeight);
            if(engine==null) return;
            if(wiredBridge)ui.post(() -> pollCameraRecovery(g));
            if(config.graphic()!=null) {
                Bitmap graphic=config.graphic(); ImageFilterRender filter=new ImageFilterRender();
                float ratio=(float)graphic.getWidth()/graphic.getHeight(), outputRatio=(float)output.width()/output.height();
                float w=Math.min(21f,20f*ratio/outputRatio),h=Math.min(20f,w*outputRatio/ratio);
                filter.setImage(graphic);filter.setScale(w,h);filter.setPosition(100f-w-3f,3f);s.getGlInterface().setFilter(filter);
            }
            metrics="Preview only · "+output.resolutionLabel()+". Nothing is being sent.";controls();
            if(!wiredBridge)ui.postDelayed(() -> { if(generation==g && state==State.PREVIEW)reset(source instanceof UsbCameraSource usb?usb.timeoutMessage():"No usable camera frame arrived.");},20_000);
        }catch(RuntimeException ignored){reset("Could not start the preview or the encoder.");}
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
            UsbCaptureTopology.Presented topology = UsbCameraSource.cameraMicrophoneTopology(context, current);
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

    private LiveHealth.Microphone monitorMicrophone() {
        if (recoveryMic == null) return LiveHealth.Microphone.UNKNOWN;
        if (recoveryMic.isMuted()) return LiveHealth.Microphone.MUTED;
        RecoveryMicrophoneRoute.Input input = recoveryMicRoute == null ? null : recoveryMicRoute.accepted();
        if (input == null) return LiveHealth.Microphone.UNKNOWN;
        return switch (input.kind()) {
            case USB -> LiveHealth.Microphone.USB_PREFERRED;
            case PHONE -> LiveHealth.Microphone.PHONE_PREFERRED;
            case DEFAULT -> LiveHealth.Microphone.ANDROID_DEFAULT;
        };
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

    void toggleRecoveryMicrophone() {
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
                if (phoneFallbackCoordinator!=null &&
                        (fallbackUsbToken==0 || !java.util.Objects.equals(identity,fallbackUsbAttachment)
                        || !phoneFallbackCoordinator.presented(fallbackUsbToken,PhoneFallbackCoordinator.Source.USB,identity,now))) {
                    cameraBridge.showSlate();return;
                }
                if (!cameraRecovery.presented(identity, now)) {
                    // A stale candidate is not an ingest failure: keep the existing output on slate.
                    cameraBridge.showSlate(); return;
                }
                if(phoneFallbackCoordinator!=null)fallbackEpochFloor=phoneFallbackCoordinator.epoch();
                phoneFallbackCoordinator=null;fallbackUsbToken=0;fallbackUsbAttachment=null;phoneFallbackPresented=false;
                refreshRecoveryMicrophone(true);
                if (state == State.PREVIEW) {
                    ready(g, CameraProfile.forVendor(identity.vendor()).label() + " camera preview ready: " + output.resolutionLabel() + ".");
                } else if (state == State.PUBLISHING) {
                    event(SessionDiagnostics.Event.USB_RESTORED);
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
                    event(SessionDiagnostics.Event.SOURCE_LOST);
                    reset("USB camera disconnected. Stream stopped; reconnect source. Recovery was not enabled."); return;
                }
                if (!cameraRecovery.cameraLost(true, android.os.SystemClock.elapsedRealtime())) {
                    event(SessionDiagnostics.Event.RECOVERY_EXPIRED);
                    reset("Camera recovery timed out. Broadcast stopped."); return;
                }
                if(phoneFallbackCoordinator==null && phoneFallbackArmed()) {
                    long now=android.os.SystemClock.elapsedRealtime(), deadline=cameraRecovery.holdDeadline();
                    if(deadline>now)phoneFallbackCoordinator=new PhoneFallbackCoordinator(true,now,deadline,fallbackEpochFloor);
                }
                refreshRecoveryMicrophone(true);
                recoveryKeyframe();
                event(SessionDiagnostics.Event.USB_RECONNECTING);
                put("Camera disconnected. Sending reconnecting slate; microphone " + recoveryMicrophoneDescription() + ".");
                controls();
            }
            @Override public void candidateRetired(CameraRecovery.Identity attachment, boolean permissionDenied) {
                if (current()) {
                    long now=android.os.SystemClock.elapsedRealtime();
                    cameraRecovery.retired(attachment, permissionDenied, now);
                    if(phoneFallbackCoordinator!=null && fallbackUsbToken!=0 &&
                        (attachment==null || java.util.Objects.equals(attachment,fallbackUsbAttachment))) {
                        phoneFallbackCoordinator.failed(fallbackUsbToken,now);
                        phoneFallbackCoordinator.retired(fallbackUsbToken,now);
                        fallbackUsbToken=0;fallbackUsbAttachment=null;
                    }
                    if (permissionDenied) {
                        event(SessionDiagnostics.Event.USB_PERMISSION_DENIED);
                        put("USB permission denied. Reconnect the camera to retry."
                            + (state == State.PUBLISHING && recover ? " Broadcast remains on slate." : ""));
                    }
                }
            }
            @Override public void phonePresented(long token) {
                if(!current() || phoneFallbackCoordinator==null || state!=State.PUBLISHING ||
                    !phoneFallbackArmed() || !cameraBridge.phoneAvailable(token) ||
                    !phoneFallbackCoordinator.presented(token,PhoneFallbackCoordinator.Source.PHONE,null,
                        android.os.SystemClock.elapsedRealtime())) {
                    if(current())cameraBridge.retirePhone(token); return;
                }
                phoneFallbackPresented=true;
                event(SessionDiagnostics.Event.PHONE_FALLBACK);
                refreshRecoveryMicrophone(true);recoveryKeyframe();
                put("Rear phone camera fallback active. Searching for USB; microphone "+recoveryMicrophoneDescription()+".");
            }
            @Override public void phoneRetired(long token) {
                if(!current() || phoneFallbackCoordinator==null || phoneFallbackCoordinator.epoch()!=token) return;
                long now=android.os.SystemClock.elapsedRealtime();
                phoneFallbackCoordinator.failed(token,now);
                if(phoneFallbackCoordinator.retired(token,now)) {
                    phoneFallbackPresented=false;event(SessionDiagnostics.Event.PHONE_RETIRED);refreshRecoveryMicrophone(true);
                    put("Phone camera closed. Continuing reconnecting slate.");
                }
            }
            @Override public void failure(String ignored) {
                if (current()) {event(SessionDiagnostics.Event.OUTPUT_FAILED);reset("Camera/slate output failed. Stream stopped safely.");}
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
            event(SessionDiagnostics.Event.RECOVERY_EXPIRED);
            reset(state == State.PREVIEW ? UsbCameraSource.inspect(context) + " No usable frame arrived. Reconnect and retry."
                : "Camera recovery timed out after 20 minutes. Broadcast stopped."); return;
        }
        if (phoneFallbackCoordinator!=null && state==State.PUBLISHING) {
            pollPhoneFallback(bridge,recovery,now);
            refreshRecoveryMicrophone(false);
            if(generation==g && engine!=null)ui.postDelayed(() -> pollCameraRecovery(g),CameraRecovery.POLL_MS);
            return;
        }
        if (bridge.presented() == StableCameraCompositor.Phase.SLATE) {
            CameraRecovery.Identity candidate = UsbCameraSource.soleCamera(context);
            // A detached/background activity may not open a new permission dialog.
            // If USB access is not already granted, continue slate until Studio resumes.
            if (candidate!=null && !BackgroundRecoveryPolicy.canStage(visible,UsbCameraSource.hasPermission(context,candidate))) {
                ui.postDelayed(() -> pollCameraRecovery(g), CameraRecovery.POLL_MS); return;
            }
            if (recovery.canAttempt(candidate, bridge.candidatePending(), now)) {
                try { if (!bridge.warmUsb(context, candidate, recovery.beginAttempt(candidate, now))) recovery.retired(now); }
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

    private void pollPhoneFallback(StableCameraCompositor bridge,CameraRecovery recovery,long now) {
        PhoneFallbackCoordinator coordinator=phoneFallbackCoordinator;
        CameraRecovery.Identity candidate=UsbCameraSource.soleCamera(context);
        // No background permission prompt. Visible owner may approve a new UVC attachment.
        boolean permitted=candidate!=null && BackgroundRecoveryPolicy.canStage(visible,UsbCameraSource.hasPermission(context,candidate));
        boolean inUsb=coordinator.source()==PhoneFallbackCoordinator.Source.USB;
        boolean usbEligible=permitted && (inUsb || recovery.canAttempt(candidate,bridge.candidatePending(),now));
        boolean permission=context.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean armed=phoneFallbackArmed();
        // Only the current successfully typed foreground session authorizes
        // background open; Camera2 still checks Android CAMERA permission.
        var d=coordinator.tick(new PhoneFallbackCoordinator.Environment(true,armed,permission,armed,
            PhoneCameraSource.available(context,StreamSourceChoice.PHONE_BACK),candidate,usbEligible),now);
        switch(d.action()) {
            case START_PHONE -> {
                if(!bridge.warmPhone(context,d.epoch(),d.timeoutMs(),phoneFallbackPermit)) {
                    coordinator.failed(d.epoch(),now);coordinator.retired(d.epoch(),now);
                }
            }
            case START_USB -> {
                fallbackUsbToken=d.epoch();fallbackUsbAttachment=d.usb();
                boolean queued=false;
                try {
                    long timeout=recovery.beginAttempt(d.usb(),now);
                    queued=bridge.warmUsb(context,d.usb(),Math.min(timeout,d.timeoutMs()));
                } catch(RuntimeException ignored) {}
                if(!queued) {
                    recovery.retired(d.usb(),false,now);
                    coordinator.failed(d.epoch(),now);coordinator.retired(d.epoch(),now);
                    fallbackUsbToken=0;fallbackUsbAttachment=null;
                }
            }
            case RETIRE_INPUT -> {
                if(d.source()==PhoneFallbackCoordinator.Source.PHONE) {
                    phoneFallbackPresented=false;
                    if(!bridge.retirePhone(d.epoch()))reset("Phone camera could not be retired safely. Broadcast stopped.");
                } else bridge.showSlate();
            }
            case STOP_RECOVERY -> { event(SessionDiagnostics.Event.RECOVERY_EXPIRED);reset("Camera recovery timed out or stopped. Broadcast stopped safely."); }
            case NONE -> {}
        }
    }

    private void ready(int g,String message) {
        if (g != generation || state != State.PREVIEW) return;
        state = State.READY;
        put(message);
        controls();
    }

    void launch(int g,String path,StreamPolicy.Mode mode,boolean normalAdaptive,boolean labAdaptive) {
        if (g != generation || engine == null || state != State.READY) return;
        if (cameraBridge != null && !cameraBridge.cameraAvailable()) {
            put("Camera preview is no longer ready. Connect again."); return;
        }
        if (phoneCamera != null && !phoneCamera.readyNow()) {
            reset("Phone camera preview is no longer ready. Connect source again."); return;
        }
        activeMode=mode;
        state = State.CONNECTING;
        everSent = false;
        reportedBitrate = -1;
        monitorSummary="";
        queueBytes = -1;
        queueStatsAt = -1;
        networkPressure = new NetworkPressureMonitor();
        requestedBitrate = configuredBitrate;
        requestedFps = StreamPolicy.FPS;
        sessionDiagnostics = new SessionDiagnostics(android.os.SystemClock.elapsedRealtime(), requestedBitrate, requestedFps);
        sessionDiagnostics.device(lastDeviceSnapshot);
        event(SessionDiagnostics.Event.CONNECT_REQUESTED);
        controller = mode() == StreamPolicy.Mode.LAB && labAdaptive
            ? new AdaptiveVideoBitrate(configuredBitrate) : null;
        // Normal video-only policy is also eligible on an explicitly selected private
        // lab endpoint with the distinct aggressive experiment disabled.
        publicAbr = normalAdaptive && controller==null ? new PublicAdaptiveVideoBitrate(configuredBitrate) : null;
        framePressure = controller == null ? null : new AdaptiveFramePressure();
        put("Connecting. Not live yet.");
        controls();
        try { engine.startStream(path); } catch (RuntimeException ignored) { reset("Could not start the stream."); return;}
        ui.postDelayed(() -> {
            if (generation == g && state == State.CONNECTING) {event(SessionDiagnostics.Event.INGEST_TIMEOUT);reset("No ingest confirmation. Stream stopped.");}
        }, 12_000);
    }

    private ConnectChecker checker(int g) {
        return new ConnectChecker() {
            @Override public void onConnectionStarted(String ignored) {}
            @Override public void onConnectionSuccess() {
                ui.post(() -> {
                    if (g != generation || state != State.CONNECTING) return;
                    state = State.PUBLISHING;
                    event(SessionDiagnostics.Event.INGEST_CONNECTED);
                    liveHealth.connected(android.os.SystemClock.elapsedRealtime());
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
                ui.post(() -> { if (g == generation) {event(SessionDiagnostics.Event.INGEST_FAILED);reset("Ingest connection failed or dropped. No automatic restart.");} });
            }
            @Override public void onNewBitrate(long bitrate) {
                final long sampleAt = android.os.SystemClock.elapsedRealtime();
                ui.post(() -> {
                    if (g != generation || state != State.PUBLISHING || engine == null || bitrate < 0) return;
                    liveHealth.upload(sampleAt,bitrate);
                    reportedBitrate = liveHealth.currentUpload(android.os.SystemClock.elapsedRealtime());
                    if (sessionDiagnostics != null && reportedBitrate >= 0)
                        sessionDiagnostics.throughput(reportedBitrate);
                });
            }
            @Override public void onStreamingStats(StreamingStatsReport report) {
                final long sampleAt = android.os.SystemClock.elapsedRealtime();
                ui.post(() -> {
                    if (g != generation || state != State.PUBLISHING || engine == null || sampleAt < queueStatsAt) return;
                    queueBytes = report.getQueueBytesOut();
                    queueStatsAt = sampleAt;
                    if (sessionDiagnostics != null) sessionDiagnostics.queue(queueBytes);
                    if (publicAbr != null) {
                        var c = engine.getStreamClient();
                        long now = android.os.SystemClock.elapsedRealtime();
                        int next = publicAbr.observe(now,sampleAt,queueBytes,report.getBitrate(),
                            c.getSentVideoFrames(),c.getDroppedVideoFrames(),c.getDroppedAudioFrames());
                        if(next!=0) {
                            try {
                                engine.setVideoBitrateOnFly(next);
                                publicAbr.applied(now,next);requestedBitrate=next;
                            } catch(RuntimeException ignored) {
                                publicAbr.codecUnavailable();
                                put("Adaptive bitrate unavailable on this encoder; continuing at the last requested setting.");
                            } finally {if(sessionDiagnostics!=null)sessionDiagnostics.request(requestedBitrate,requestedFps);}
                        }
                        return; // Never combine ordinary video-only and lab cadence controllers.
                    }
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
                ui.post(() -> { if (g == generation) {event(SessionDiagnostics.Event.INGEST_DISCONNECTED);reset("Ingest disconnected. No automatic restart.");} });
            }
            @Override public void onAuthError() {
                ui.post(() -> { if (g == generation) {event(SessionDiagnostics.Event.INGEST_REJECTED);reset("Ingest rejected access. Check the server URL and stream key.");} });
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
        if (now - lastVideoAt > 7000) {event(SessionDiagnostics.Event.VIDEO_TIMEOUT); reset("No video packets for seven seconds. Stream stopped safely."); return; }
        if (sent > 0 && !everSent) {
            everSent = true;
            event(SessionDiagnostics.Event.FIRST_VIDEO_SENT);
            renderMonitorBadge();
            if (cameraRecovery == null || !cameraRecovery.holding())
                put(mode() == StreamPolicy.Mode.LAB ? "Publishing to private lab." : "Video sent to ingest. Check the platform for public playback.");
        }
        long measuredUpload = liveHealth.currentUpload(now);
        monitorSummary=liveHealth.summary(now,dropped,droppedAudio,monitorMicrophone());
        metrics = ((measuredUpload < 0 ? "Upload unavailable" : measuredUpload / 1000 + " kb/s up")
            + "  ·  " + sent + " video packets sent  ·  "
            + dropped + " video packets dropped  ·  " + droppedAudio + " audio packets dropped"
            + "\n" + LiveHealth.micLabel(monitorMicrophone())
            + "\nTarget: " + (requestedBitrate / 1000)
            + " kb/s  ·  Queue: " + (queueBytes < 0 || networkPressure == null || networkPressure.estimatedQueueMs() < 0
                ? "—" : queueBytes / 1024 + " KiB") + "  ·  FPS cap: " + requestedFps
            + "  ·  " + getString(pressureText()));
        controls();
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

    int reliefTarget() {
        // The private adaptive experiment owns its own bitrate and frame
        // pressure changes. Never race it with a manual lower-target request.
        if (state != State.PUBLISHING || engine == null || controller != null || publicAbr != null || networkPressure == null) return 0;
        return networkPressure.lowerTarget(android.os.SystemClock.elapsedRealtime(),requestedBitrate);
    }

    void lowerVideoBitrate() {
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

    void reset(String message) {
        ++generation; // Late callbacks cannot revive a previous stream.
        if (sessionDiagnostics != null) sessionDiagnostics.finish(android.os.SystemClock.elapsedRealtime());
        RtmpStream old = engine;
        engine = null;
        activeOutput = null;
        activeRecoveryOptIn = false;
        if(phoneFallbackPermit!=null)phoneFallbackPermit.close();
        phoneFallbackPermit=null;phoneFallbackCoordinator=null;
        activePhoneFallbackRequested=phoneFallbackPresented=false;
        fallbackUsbToken=fallbackEpochFloor=0;fallbackUsbAttachment=null;
        stopRecoveryMicrophoneRouting();
        if (cameraRecovery != null) cameraRecovery.close();
        cameraRecovery = null;
        cameraBridge = null;
        phoneCamera = null;
        actualCamera=null; activeSource=null; activeMode=null; previewAttached=false; previewOwnership.clear();
        recoveryMic = null;
        controller = null;
        publicAbr = null;
        framePressure = null;
        networkPressure = null;
        queueStatsAt = -1;
        state = State.STOPPED;
        activeSynthetic = false;

        if (old != null) {
            try { if (old.isStreaming()) old.stopStream(); } catch (RuntimeException ignored) {}
            try { old.release(); } catch (RuntimeException ignored) {}
        }
        metrics=""; monitorSummary=""; everSent=false;
        put(message); owner.ended();
    }
}
