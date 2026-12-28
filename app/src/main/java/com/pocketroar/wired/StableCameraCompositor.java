package com.pocketroar.wired;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.opengl.EGL14;
import android.opengl.EGLExt;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.OrientationForced;
import com.pedro.encoder.input.sources.video.VideoSource;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** One clocked encoder-facing output. Each camera attempt owns a separate input BufferQueue. */
final class StableCameraCompositor extends VideoSource {
    enum Phase { ORIGINAL, SLATE, REPLACEMENT }
    private final int W, H;
    private final StreamPolicy.Output outputFormat;
    private static final float[] SLATE_TRANSFORM = {1,0,0,0, 0,-1,0,0, 0,0,1,0, 0,1,0,1};
    private static final int INPUT_W = 320, INPUT_H = 180;
    interface Observer {
        void cameraPresented(CameraRecovery.Identity identity);
        void slatePresented();
        void failure(String status);
        default void phonePresented(long attemptToken) {}
        default void phoneRetired(long attemptToken) {}
        default void candidateRetired() {}
        default void candidateRetired(CameraRecovery.Identity attachment, boolean permissionDenied) { candidateRetired(); }
    }
    private final Bitmap slate;
    private final Handler callbacks;
    private final Observer observer;
    private final boolean fixtureMode;
    private volatile Worker worker;
    private Worker retiringWorker;

    private StableCameraCompositor(Bitmap slate, Handler callbacks, Observer observer, boolean fixtureMode, StreamPolicy.Output output) {
        this.outputFormat = Objects.requireNonNull(output);
        W = output.width(); H = output.height();
        this.slate = slate;
        this.callbacks = callbacks;
        this.observer = observer;
        this.fixtureMode = fixtureMode;
    }

    static StableCameraCompositor experimental(boolean optedIn, Handler callbacks, Observer observer) {
        return experimental(optedIn, callbacks, observer, StreamPolicy.Output.LANDSCAPE);
    }

    static StableCameraCompositor experimental(boolean optedIn, Handler callbacks, Observer observer, StreamPolicy.Output output) {
        if (!CameraRecovery.canArm(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE, false, optedIn))
            throw new IllegalArgumentException("Experimental camera recovery requires explicit owner opt-in");
        return new StableCameraCompositor(null, Objects.requireNonNull(callbacks),
            Objects.requireNonNull(observer), false, output);
    }

    /** Portrait composition itself does not authorize broadcast gap recovery.
     * The activity may warm the initial sole attachment; on loss it must stop
     * unless the existing independent experimental recovery policy was armed. */
    static StableCameraCompositor forPortrait(Handler callbacks, Observer observer, StreamPolicy.Output output) {
        if (output != StreamPolicy.Output.PORTRAIT) throw new IllegalArgumentException("Portrait output required");
        return new StableCameraCompositor(null, Objects.requireNonNull(callbacks), Objects.requireNonNull(observer), false, output);
    }

    static StableCameraCompositor fixture() { return fixture(StreamPolicy.Output.LANDSCAPE); }

    static StableCameraCompositor fixture(StreamPolicy.Output output) {
        if (!BuildConfig.DEBUG || !BuildConfig.WIRED_DEBUG_MODE)
            throw new IllegalStateException("Requires a private debug lab");
        return new StableCameraCompositor(null, null, null, true, output);
    }

    private volatile Phase presented;
    private volatile long phaseFrames;
    private volatile String error;
    private volatile int firstReplacementFrames;
    private volatile String candidateResult;
    private volatile boolean candidatePending;

    @Override public boolean create(int width, int height, int fps, int rotation) {
        return outputFormat.acceptsBaseSource(width, height, fps, rotation);
    }

    @Override public OrientationConfig getOrientationConfig() {
        // The composed texture already has final orientation and dimensions.
        // NONE + explicit fields prevents SDK orientation sensor from rotating it twice.
        return outputFormat.portrait() ? new OrientationConfig(0, true, OrientationForced.NONE)
            : new OrientationConfig(0, false, OrientationForced.LANDSCAPE);
    }

    @Override public boolean isRunning() { return worker != null; }
    Phase presented() { return presented; }
    long phaseFrames() { return phaseFrames; }
    String error() { return error; }
    int cutovers() { return firstReplacementFrames; }
    String candidateResult() { return candidateResult; }
    boolean candidatePending() { return candidatePending; }

    /** Local slate only. Caller owns the explicit stream Stop policy. */
    void showSlate() {
        Worker current = worker;
        if (current == null) throw new IllegalStateException("Bridge is not running");
        current.handler.post(() -> {
            if (worker == current) {
                if (!fixtureMode || current.cameraCandidate != null)
                    current.retireCandidate("Camera switched to slate");
                else if (current.phase != Phase.ORIGINAL) return;
                current.phase = Phase.SLATE;
            }
        });
    }

    /**
     * Stage one explicitly selected UVC attachment. Call only when the owner policy permits the
     * swap; this class never retries, changes destinations, or restarts a publisher.
     */
    synchronized boolean warmUsb(Context c, CameraRecovery.Identity expected, long timeoutMs) {
        Worker current = worker;
        if (current == null) throw new IllegalStateException("Bridge is not running");
        if (expected == null || timeoutMs < 1000 || timeoutMs > 30_000)
            throw new IllegalArgumentException("Select one UVC attachment and bound prewarm to 1–30 seconds");
        if (candidatePending || current.phoneReleasePending || presented != Phase.SLATE) return false;
        // Reserve before posting; queue delay is part of the attempt deadline.
        candidatePending = true;
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        Context app = c.getApplicationContext();
        boolean queued = current.handler.post(() -> {
            if (worker != current) return;
            if (error != null || current.phoneReleasePending || current.phase != Phase.SLATE || current.replacementTexture != null
                    || SystemClock.elapsedRealtime() >= deadline) {
                candidatePending = false;
                current.notifyRetired(expected, false);
                return;
            }
            current.beginUsb(app, expected, deadline);
        });
        if (!queued) candidatePending = false;
        return queued;
    }

    /** Held adapter: requires explicit current visible-session capability; no call site
     * in the public session. Does not grant Android permission or promote FGS types. */
    synchronized boolean warmPhone(Context c, long attemptToken, long timeoutMs,
            PhoneFallbackOpenPermit currentOpenPermit) {
        Worker current = worker;
        if (current == null || fixtureMode || currentOpenPermit == null || !currentOpenPermit.getAsBoolean()
                || attemptToken <= 0 || timeoutMs < 1000 || timeoutMs > 30_000
                || c.checkSelfPermission(android.Manifest.permission.CAMERA)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        if (candidatePending || current.phoneReleasePending || presented != Phase.SLATE) return false;
        candidatePending = true;
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        Context app = c.getApplicationContext();
        boolean queued = current.handler.post(() -> {
            if (worker != current) return;
            if (error != null || current.phoneReleasePending || current.phase != Phase.SLATE || current.replacementTexture != null
                    || !currentOpenPermit.getAsBoolean() || SystemClock.elapsedRealtime() >= deadline) {
                candidatePending = false;
                current.notifyPhoneRetired(attemptToken);
                return;
            }
            current.beginPhone(app, attemptToken, deadline,currentOpenPermit);
        });
        if (!queued) candidatePending = false;
        return queued;
    }

    boolean cameraAvailable() {
        Worker current = worker;
        CameraInputSource camera = current == null ? null : current.cameraCandidate;
        return current != null && worker == current && presented == Phase.REPLACEMENT
            && !candidatePending && current.candidateApproved && camera instanceof UsbCameraSource && camera.readyNow();
    }

    /** Fence owner-directed phone retirement against a newer attachment. */
    boolean retirePhone(long attemptToken) {
        Worker current=worker;
        if (current == null || attemptToken <= 0) return false;
        return current.handler.post(() -> {
            if (worker == current && current.stagedPhoneToken == attemptToken)
                current.retireCandidate("Phone fallback retired; reconnecting slate");
        });
    }

    boolean phoneAvailable(long attemptToken) {
        Worker current = worker;
        CameraInputSource camera = current == null ? null : current.cameraCandidate;
        return current != null && worker == current && presented == Phase.REPLACEMENT
            && !candidatePending && current.candidateApproved && current.stagedPhoneToken == attemptToken
            && camera instanceof PhoneCameraSource && camera.readyNow();
    }

    void delayReplacement(long delayMs) {
        if (!fixtureMode) throw new IllegalStateException("Synthetic input is instrumentation only");
        Worker current = worker;
        if (current == null) throw new IllegalStateException("Bridge is not running");
        current.handler.post(() -> {
            if (worker != current || current.phase != Phase.ORIGINAL) return;
            current.phase = Phase.SLATE;
            current.handler.postDelayed(current::beginReplacement, delayMs);
        });
    }

    void warmMarkerAfterRetirement() {
        if (!fixtureMode) throw new IllegalStateException("Synthetic input is instrumentation only");
        Worker current = worker;
        if (current == null) throw new IllegalStateException("Bridge is not running");
        current.handler.post(() -> {
            if (worker == current && current.phase == Phase.SLATE && current.replacementTexture == null)
                current.beginReplacement();
        });
    }

    void warmWithoutFrames(long timeoutMs) {
        if (!fixtureMode) throw new IllegalStateException("Empty input is instrumentation only");
        Worker current = worker;
        if (current == null) throw new IllegalStateException("Bridge is not running");
        current.handler.post(() -> {
            if (worker != current || current.phase != Phase.SLATE || current.replacementTexture != null) return;
            current.beginCandidate(SystemClock.elapsedRealtime() + timeoutMs);
        });
    }

    @Override public synchronized void start(SurfaceTexture texture) {
        if (worker != null) return;
        if (retiringWorker != null && retiringWorker.cleaned.getCount() != 0)
            throw new IllegalStateException("Prior EGL output teardown is still pending");
        retiringWorker = null;
        error = null;
        presented = null;
        phaseFrames = 0;
        firstReplacementFrames = 0;
        candidateResult = null;
        candidatePending = false;
        setSurfaceTexture(texture);
        texture.setDefaultBufferSize(W, H);
        Worker next = new Worker(texture);
        worker = next;
        next.handler.post(next::initialize);
    }

    @Override public synchronized void stop() {
        Worker current = worker;
        if (current == null) return;
        worker = null;
        retiringWorker = current;
        current.handler.removeCallbacksAndMessages(null);
        current.handler.post(current::cleanup);
        try {
            if (current.cleaned.await(2, TimeUnit.SECONDS)) retiringWorker = null;
            else error = "EGL cleanup timed out";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "EGL cleanup interrupted";
        }
    }

    @Override public void release() { stop(); }

    private final class Worker {
        final HandlerThread thread = new HandlerThread("wired-camera-bridge");
        final Handler handler;
        final Surface output;
        final CountDownLatch cleaned = new CountDownLatch(1);
        final float[] transform = new float[16];
        final FloatBuffer vertices = mesh(new PortraitFraming.Crop(0,0,1,1));
        final FloatBuffer cameraVertices = mesh(PortraitFraming.centerCrop(StreamPolicy.WIDTH, StreamPolicy.HEIGHT, W, H));
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface outWindow = EGL14.EGL_NO_SURFACE, inWindow = EGL14.EGL_NO_SURFACE;
        EGLConfig config;
        SurfaceTexture replacementTexture;
        Surface replacementSurface;
        volatile CameraInputSource cameraCandidate;
        volatile boolean candidateApproved;
        long nextIdentityCheckMs;
        volatile long candidateEpoch;
        volatile long presentationEpoch;
        RecoveryInputReadiness readiness;
        static final long USB_FRAME_STALL_MS = 1000;
        Phase phase = fixtureMode ? Phase.ORIGINAL : Phase.SLATE;
        int slateProgram, slateTexture;
        CameraRecovery.Identity stagedIdentity;
        volatile long stagedPhoneToken;
        volatile boolean phoneReleasePending;
        boolean phoneStartInvoked;
        android.hardware.camera2.CameraManager phoneManager;
        android.hardware.camera2.CameraManager.AvailabilityCallback phoneAvailability;
        PhoneCameraReleaseWitness phoneReleaseWitness;
        long releasedPhoneToken;
        FloatBuffer phoneVertices;
        int program, externalTexture, pos, uv, matrix;
        boolean pendingInput, inputOutstanding, inputReady;
        long startUptime, tickOrdinal, inputTimeNs, clockNs;

        Worker(SurfaceTexture texture) {
            output = new Surface(texture);
            thread.start();
            handler = new Handler(thread.getLooper());
        }

        FloatBuffer mesh(PortraitFraming.Crop crop) {
            return ByteBuffer.allocateDirect(16 * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
                .put(new float[]{-1,-1,crop.left(),crop.bottom(), 1,-1,crop.right(),crop.bottom(),
                    -1,1,crop.left(),crop.top(), 1,1,crop.right(),crop.top()});
        }

        void initialize() {
            if (worker != this) return;
            try {
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                check(display != EGL14.EGL_NO_DISPLAY, "display");
                int[] versions = new int[2];
                check(EGL14.eglInitialize(display, versions, 0, versions, 1), "init");
                int[] rgbWindow = { EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    0x3142, 1, EGL14.EGL_NONE }; // EGL_RECORDABLE_ANDROID
                EGLConfig[] configs = new EGLConfig[1];
                int[] count = new int[1];
                check(EGL14.eglChooseConfig(display, rgbWindow, 0, configs, 0, 1, count, 0) && count[0] > 0,
                    "recordable window config");
                config = configs[0];
                context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                    new int[]{ EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE }, 0);
                check(context != EGL14.EGL_NO_CONTEXT, "context");
                outWindow = window(output);
                makeCurrent(outWindow);
                if (!fixtureMode) prepareSlate();
                startUptime = SystemClock.uptimeMillis();
                handler.post(this::tick);
            } catch (RuntimeException e) { fail(e); }
        }

        void beginReplacement() {
            if (worker != this || phase != Phase.SLATE || error != null) return;
            try {
                openInput(INPUT_W, INPUT_H);
                replacementSurface = new Surface(replacementTexture);
                inWindow = window(replacementSurface);
            } catch (RuntimeException e) { fail(e); }
        }

        boolean beginCandidate(long deadline) {
            try {
                openInput(StreamPolicy.WIDTH, StreamPolicy.HEIGHT);
                candidatePending = true;
                candidateResult = "Waiting for replacement texture";
                readiness = new RecoveryInputReadiness(deadline, USB_FRAME_STALL_MS);
                return true;
            } catch (RuntimeException e) {
                retireCandidate("Could not create replacement texture");
                return false;
            }
        }

        void beginUsb(Context app, CameraRecovery.Identity expected, long deadline) {
            if (!beginCandidate(deadline)) return;
            if (worker != this || SystemClock.elapsedRealtime() >= deadline) {
                retireCandidate("Camera attempt expired before opening USB");
                return;
            }
            stagedIdentity = expected;
            final long epoch = candidateEpoch;
            try {
                UsbCameraSource camera = new UsbCameraSource(app, handler, new UsbCameraSource.Observer() {
                    @Override public void waiting(String ignored) {}
                    @Override public void ready(String ignored) {
                        // The current USB lifecycle has proven an actual frame. Independently
                        // require a latched drawable input and successful output swap before cutover.
                        if (worker == Worker.this && candidateEpoch == epoch && cameraCandidate != null)
                            candidateApproved = true;
                    }
                    @Override public void lost(String status) {
                        // Retire this input queue before the supervisor starts its next attempt.
                        if (worker == Worker.this && candidateEpoch == epoch)
                            retireCandidate(status);
                    }
                    @Override public void permissionDenied(String status) {
                        if (worker == Worker.this && candidateEpoch == epoch)
                            retireCandidate(status, true);
                    }
                }, expected);
                cameraCandidate = camera;
                if (!camera.init(StreamPolicy.WIDTH, StreamPolicy.HEIGHT, StreamPolicy.FPS, 0))
                    throw new IllegalStateException("Camera candidate rejected output format");
                if (worker != this || SystemClock.elapsedRealtime() >= deadline) {
                    retireCandidate("Camera attempt expired before opening USB");
                    return;
                }
                camera.start(replacementTexture);
            } catch (RuntimeException e) {
                retireCandidate("USB candidate setup failed");
            }
        }

        void beginPhone(Context app, long token, long deadline, PhoneFallbackOpenPermit currentOpenPermit) {
            stagedPhoneToken = token;
            if (!beginCandidate(deadline)) return;
            final long epoch = candidateEpoch;
            try {
                PhoneCameraSource camera = new PhoneCameraSource(app,handler,new CameraInputSource.Observer() {
                    @Override public void waiting(String ignored) {}
                    @Override public void ready(String ignored) {
                        if (worker == Worker.this && candidateEpoch == epoch && cameraCandidate instanceof PhoneCameraSource)
                            candidateApproved = true;
                    }
                    @Override public void lost(String status) {
                        if (worker == Worker.this && candidateEpoch == epoch) retireCandidate(status);
                    }
                },StreamSourceChoice.PHONE_BACK,outputFormat);
                cameraCandidate = camera;
                if (!camera.init(StreamPolicy.WIDTH, StreamPolicy.HEIGHT, StreamPolicy.FPS, 0))
                    throw new IllegalStateException("Phone candidate format unavailable");
                phoneVertices = ByteBuffer.allocateDirect(16*Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
                    .put(camera.compositorMesh(W,H));
                if (worker != this || !currentOpenPermit.getAsBoolean() || SystemClock.elapsedRealtime() >= deadline)
                    throw new IllegalStateException("Phone candidate opening expired");
                replacementTexture.setDefaultBufferSize(camera.captureWidth(),camera.captureHeight());
                phoneManager=app.getSystemService(android.hardware.camera2.CameraManager.class);
                if(phoneManager==null)throw new IllegalStateException("Camera availability unavailable");
                PhoneCameraReleaseWitness witness=new PhoneCameraReleaseWitness();
                phoneReleaseWitness=witness;
                phoneAvailability=new android.hardware.camera2.CameraManager.AvailabilityCallback() {
                    @Override public void onCameraUnavailable(String id){if(phoneReleaseWitness==witness)witness.unavailable(id);}
                    @Override public void onCameraAvailable(String id){
                        if(worker==Worker.this && phoneReleaseWitness==witness && witness.available(id) && phoneReleasePending){
                            long token=releasedPhoneToken;clearPhoneReleaseObserver();phoneReleasePending=false;
                            notifyPhoneRetired(token);
                        }
                    }
                };
                phoneManager.registerAvailabilityCallback(phoneAvailability,handler);
                phoneStartInvoked=true;
                camera.start(replacementTexture);
            } catch(RuntimeException e) { retireCandidate("Phone candidate setup failed; slate retained"); }
        }

        void openInput(int width, int height) {
            makeCurrent(outWindow);
            if (program == 0) program = shaders(true);
            pos = GLES20.glGetAttribLocation(program, "position");
            uv = GLES20.glGetAttribLocation(program, "uv");
            matrix = GLES20.glGetUniformLocation(program, "transform");
            int[] id = new int[1];
            GLES20.glGenTextures(1, id, 0);
            externalTexture = id[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, externalTexture);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            replacementTexture = new SurfaceTexture(externalTexture);
            replacementTexture.setDefaultBufferSize(width, height);
            long epoch = ++candidateEpoch;
            replacementTexture.setOnFrameAvailableListener(ignored -> {
                if (worker == this && candidateEpoch == epoch) pendingInput = true;
            }, handler);
        }

        void retireCandidate(String reason) { retireCandidate(reason, false); }
        void retireCandidate(String reason, boolean permissionDenied) {
            CameraRecovery.Identity retiredAttachment = stagedIdentity;
            long retiredPhone = stagedPhoneToken;
            if(retiredPhone!=0 && phoneStartInvoked) phoneReleasePending=true;
            ++candidateEpoch;
            candidatePending = false;
            candidateApproved = false;
            nextIdentityCheckMs = 0;
            pendingInput = inputOutstanding = inputReady = false;
            inputTimeNs = 0;
            if (readiness != null) readiness.close();
            readiness = null;
            phase = Phase.SLATE;
            stagedIdentity = null;
            stagedPhoneToken = 0;
            phoneVertices = null;
            candidateResult = reason;
            CameraInputSource candidate = cameraCandidate;
            cameraCandidate = null;
            boolean waitForPhoneClose=retiredPhone!=0 && phoneStartInvoked && candidate instanceof PhoneCameraSource;
            if(waitForPhoneClose) {
                phoneReleasePending=true;releasedPhoneToken=retiredPhone;
                phoneReleaseWitness.closeRequested(((PhoneCameraSource)candidate).currentCameraIdForRelease());
            }
            phoneStartInvoked=false;
            if (candidate != null) candidate.release();
            // Each attempt owns a fresh GL name and BufferQueue. Never reconnect the
            // next helper to a surface whose old async producer is being released.
            if (replacementTexture != null) {
                replacementTexture.setOnFrameAvailableListener(null);
                replacementTexture.release();
                replacementTexture = null;
            }
            if (externalTexture != 0) {
                GLES20.glDeleteTextures(1, new int[]{externalTexture}, 0);
                externalTexture = 0;
            }
            if (retiredPhone != 0) {
                if(!waitForPhoneClose){clearPhoneReleaseObserver();phoneReleasePending=false;notifyPhoneRetired(retiredPhone);}
                else candidateResult="Waiting for exact rear camera release";
            } else notifyRetired(retiredAttachment, permissionDenied);
        }

        void notifyRetired(CameraRecovery.Identity attachment, boolean permissionDenied) {
            if (observer != null && worker == this) {
                long epoch = candidateEpoch;
                callbacks.post(() -> { if (worker == this && candidateEpoch == epoch) observer.candidateRetired(attachment, permissionDenied); });
            }
        }

        void clearPhoneReleaseObserver() {
            if(phoneManager!=null && phoneAvailability!=null) {
                try { phoneManager.unregisterAvailabilityCallback(phoneAvailability); } catch(RuntimeException ignored){}
            }
            phoneManager=null;phoneAvailability=null;phoneReleaseWitness=null;releasedPhoneToken=0;
        }

        void notifyPhoneRetired(long token) {
            // One input can be staged only after the session receives this actual
            // post-release notification. A late callback cannot identify a new input.
            if (observer != null && worker == this) callbacks.post(() -> {
                if (worker == this) observer.phoneRetired(token);
            });
        }

        void tick() {
            if (worker != this || error != null) return;
            try {
                long nowNs = System.nanoTime();
                clockNs = Math.max(clockNs + 1, nowNs);
                if (inWindow != EGL14.EGL_NO_SURFACE && !inputOutstanding) {
                    makeCurrent(inWindow);
                    marker(INPUT_W, INPUT_H, 0.02f, 0.19f, 0.87f);
                    swap(inWindow, clockNs);
                    inputOutstanding = true;
                }

                makeCurrent(outWindow);
                if (pendingInput) {
                    pendingInput = false;
                    try {
                        replacementTexture.updateTexImage();
                        inputOutstanding = false;
                        long timestamp = replacementTexture.getTimestamp();
                        if (readiness != null ? readiness.latch(timestamp, SystemClock.elapsedRealtime())
                                : timestamp > inputTimeNs) {
                            inputTimeNs = timestamp;
                            replacementTexture.getTransformMatrix(transform);
                            inputReady = true;
                        }
                    } catch (RuntimeException e) {
                        if (readiness == null) throw e;
                        retireCandidate("Camera texture could not be latched; slate restored");
                    }
                }

                if (readiness != null) {
                    switch (readiness.state(SystemClock.elapsedRealtime())) {
                        case TIMED_OUT -> retireCandidate("Candidate timed out without a drawable frame");
                        case STALLED -> retireCandidate("Camera frames stopped; slate restored");
                        default -> {}
                    }
                }

                long nowMs = SystemClock.elapsedRealtime();
                if (cameraCandidate != null && candidateApproved && nowMs >= nextIdentityCheckMs) {
                    nextIdentityCheckMs = nowMs + 500;
                    if (!cameraCandidate.readyNow()) retireCandidate("Camera attachment or permission changed; slate restored");
                }
                Phase frame = phase;
                if (inputReady && (cameraCandidate == null || candidateApproved)) {
                    try {
                        sample();
                        if (readiness == null || readiness.eligibleForOutput(SystemClock.elapsedRealtime()))
                            frame = Phase.REPLACEMENT;
                        else retireCandidate("Camera deadline passed before output; slate restored");
                    } catch (RuntimeException e) {
                        if (readiness == null) throw e;
                        retireCandidate("Camera texture draw failed; slate restored");
                    }
                }
                if (frame != Phase.REPLACEMENT || !inputReady) {
                    frame = phase = fixtureMode && phase == Phase.ORIGINAL ? Phase.ORIGINAL : Phase.SLATE;
                    if (frame == Phase.ORIGINAL) marker(W, H, 0.05f, 0.78f, 0.08f);
                    else if (fixtureMode) marker(W, H, 0.95f, 0.53f, 0.02f);
                    else drawSlate();
                }
                if (worker != this) return;
                swap(outWindow, clockNs);
                if (worker != this) return;
                if (readiness != null && frame == Phase.REPLACEMENT
                        && readiness.presented(SystemClock.elapsedRealtime())) {
                    candidatePending = false;
                    candidateResult = stagedPhoneToken != 0 ? "Replacement phone texture presented" : "Replacement USB texture presented";
                }
                if (readiness != null && frame == Phase.REPLACEMENT
                        && readiness.state(SystemClock.elapsedRealtime()) != RecoveryInputReadiness.State.LIVE) {
                    // EGL swap cannot be cancelled if it crossed the deadline in flight.
                    // Do not signal camera-ready; the next submitted frame is slate.
                    retireCandidate("USB candidate deadline passed during output swap");
                    if (worker == this) handler.post(this::tick);
                    return;
                }
                if (presented != frame) {
                    phaseFrames = 0;
                    if (frame == Phase.REPLACEMENT) {
                        firstReplacementFrames++;
                    }
                    presented = frame;
                    if (frame == Phase.SLATE) notifyPresented(null);
                    else if (frame == Phase.REPLACEMENT) {
                        if (stagedPhoneToken != 0) notifyPhonePresented(stagedPhoneToken);
                        else notifyPresented(stagedIdentity);
                    }
                }
                phaseFrames++;
                phase = frame;
                long now = SystemClock.uptimeMillis();
                tickOrdinal = Math.max(tickOrdinal + 1, (now - startUptime) * StreamPolicy.FPS / 1000L + 1);
                handler.postAtTime(this::tick, startUptime + (tickOrdinal * 1000L + StreamPolicy.FPS - 1) / StreamPolicy.FPS);
            } catch (RuntimeException e) { fail(e); }
        }

        void notifyPresented(CameraRecovery.Identity identity) {
            if (observer == null) return;
            long transition = ++presentationEpoch;
            long candidate = candidateEpoch;
            callbacks.post(() -> {
                if (worker != this || presentationEpoch != transition
                    || (identity != null && candidateEpoch != candidate)) return;
                if (identity == null) observer.slatePresented();
                else observer.cameraPresented(identity);
            });
        }

        void notifyPhonePresented(long token) {
            if (observer == null) return;
            long transition=++presentationEpoch, candidate=candidateEpoch;
            callbacks.post(() -> {
                if (worker == this && presentationEpoch == transition && candidateEpoch == candidate)
                    observer.phonePresented(token);
            });
        }

        void prepareSlate() {
            slateProgram = shaders(false);
            int[] id = new int[1];
            GLES20.glGenTextures(1, id, 0);
            slateTexture = id[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, slateTexture);
            for (int name : new int[]{GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER})
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, name, GLES20.GL_LINEAR);
            for (int name : new int[]{GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T})
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, name, GLES20.GL_CLAMP_TO_EDGE);
            Bitmap image = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(image);
                canvas.drawColor(Color.rgb(18, 24, 29));
                if (slate != null) canvas.drawBitmap(slate, null, new Rect(0, 0, W, H), null);
                else {
                    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    paint.setTypeface(Typeface.DEFAULT_BOLD);
                    paint.setColor(Color.rgb(94, 242, 186));
                    paint.setTextSize(35);
                    paint.setTextAlign(Paint.Align.CENTER);
                    canvas.drawText("POCKETROAR / WIRED", W / 2f, H * .17f, paint);
                    paint.setColor(Color.WHITE);
                    paint.setTextSize(65);
                    float max = W * .84f;
                    float measured = paint.measureText("Camera reconnecting");
                    if (measured > max) paint.setTextSize(65 * max / measured);
                    canvas.drawText("Camera reconnecting", W / 2f, H * .46f, paint);
                }
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0);
                check(GLES20.glGetError() == GLES20.GL_NO_ERROR, "slate upload");
            } finally {
                image.recycle();
            }
        }

        void drawSlate() {
            matrixDraw(slateProgram, GLES20.GL_TEXTURE_2D, slateTexture,
                GLES20.glGetAttribLocation(slateProgram, "position"),
                GLES20.glGetAttribLocation(slateProgram, "uv"),
                GLES20.glGetUniformLocation(slateProgram, "transform"), SLATE_TRANSFORM, vertices);
        }

        void marker(int width, int height, float r, float g, float b) {
            GLES20.glViewport(0, 0, width, height);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            GLES20.glClearColor(r, g, b, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
            // Moving white bar lets the receiver distinguish fresh frames from a frozen marker.
            GLES20.glScissor((int) ((clockNs / 6_000_000L) % (width - 24)), height / 16, 24, height / 10);
            GLES20.glClearColor(1f, 1f, 1f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        }

        void sample() {
            matrixDraw(program, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, externalTexture, pos, uv, matrix, transform, phoneVertices == null ? cameraVertices : phoneVertices);
        }

        void matrixDraw(int program, int target, int texture, int pos, int uv, int matrix, float[] transform, FloatBuffer mesh) {
            GLES20.glViewport(0, 0, W, H);
            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(target, texture);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "camera"), 0);
            GLES20.glUniformMatrix4fv(matrix, 1, false, transform, 0);
            mesh.position(0);
            GLES20.glEnableVertexAttribArray(pos);
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 16, mesh);
            mesh.position(2);
            GLES20.glEnableVertexAttribArray(uv);
            GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 16, mesh);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(pos);
            GLES20.glDisableVertexAttribArray(uv);
            check(GLES20.glGetError() == GLES20.GL_NO_ERROR, "external texture draw");
        }

        EGLSurface window(Surface surface) {
            EGLSurface result = EGL14.eglCreateWindowSurface(display, config, surface, new int[]{ EGL14.EGL_NONE }, 0);
            check(result != EGL14.EGL_NO_SURFACE, "window surface");
            return result;
        }

        void makeCurrent(EGLSurface surface) {
            check(EGL14.eglMakeCurrent(display, surface, surface, context), "makeCurrent");
        }

        void swap(EGLSurface surface, long timestamp) {
            check(EGLExt.eglPresentationTimeANDROID(display, surface, timestamp), "presentation time");
            check(EGL14.eglSwapBuffers(display, surface), "swap");
        }

        void fail(RuntimeException e) {
            if (worker != this) return;
            error = e.getMessage() == null ? "Stable camera output failed" : e.getMessage();
            if (observer != null) callbacks.post(() -> {
                if (worker == this) observer.failure(error);
            });
        }

        void cleanup() {
            try {
                if (readiness != null || cameraCandidate != null) retireCandidate("Replacement candidate stopped");
                clearPhoneReleaseObserver();phoneReleasePending=false;
                if (replacementTexture != null) replacementTexture.setOnFrameAvailableListener(null);
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (inWindow != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, inWindow);
                    if (outWindow != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, outWindow);
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                    // RootEncoder has its own EGL context on the same display. Match only our initialize.
                    EGL14.eglTerminate(display);
                }
                EGL14.eglReleaseThread();
            } finally {
                if (replacementSurface != null) replacementSurface.release();
                if (replacementTexture != null) replacementTexture.release();
                output.release();
                cleaned.countDown();
                thread.quitSafely();
            }
        }
    }

    private static int shaders(boolean external) {
        int v = shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 position; attribute vec2 uv; "
            + "uniform mat4 transform; varying vec2 coordinate; void main() { "
            + "gl_Position=vec4(position,0.,1.); coordinate=(transform*vec4(uv,0.,1.)).xy; }");
        int f = shader(GLES20.GL_FRAGMENT_SHADER, (external ? "#extension GL_OES_EGL_image_external : require\n" : "")
            + "precision mediump float; uniform " + (external ? "samplerExternalOES" : "sampler2D")
            + " camera; varying vec2 coordinate; "
            + "void main() { gl_FragColor=texture2D(camera,coordinate); }");
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        int[] success = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, success, 0);
        GLES20.glDeleteShader(v);
        GLES20.glDeleteShader(f);
        check(success[0] == GLES20.GL_TRUE, "shader link");
        return p;
    }

    private static int shader(int type, String text) {
        int id = GLES20.glCreateShader(type);
        GLES20.glShaderSource(id, text);
        GLES20.glCompileShader(id);
        int[] success = new int[1];
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, success, 0);
        check(success[0] == GLES20.GL_TRUE, "shader compile");
        return id;
    }

    private static void check(boolean passed, String operation) {
        if (!passed) throw new IllegalStateException("Bridge EGL/GL failed: " + operation);
    }
}
