package com.pocketroar.wired;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbEndpoint;
import android.os.Handler;
import android.view.Surface;
import com.herohan.uvcapp.CameraHelper;
import com.herohan.uvcapp.CameraException;
import com.herohan.uvcapp.ICameraHelper;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.OrientationForced;
import com.serenegiant.usb.Size;
import com.serenegiant.usb.UVCCamera;
import com.serenegiant.utils.UVCUtils;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicBoolean;

// One camera session; the UVC library renders onto the shared encoder/preview input Surface.
final class UsbCameraSource extends CameraInputSource {
    private final Handler ui;
    private final Context context;
    private volatile String stage = "No USB camera detected.";
    private final Observer observer;
    private final CameraRecovery.Identity expectedAttachment;
    private volatile CameraHelper helper;
    private volatile boolean running;
    private UsbPreviewLifecycle lifecycle;
    private Surface pipe;

    UsbCameraSource(Context context, Handler ui, Observer observer) {
        this(context, ui, observer, null);
    }
    UsbCameraSource(Context context, Handler ui, Observer observer, CameraRecovery.Identity expectedAttachment) {
        this.context = context.getApplicationContext(); this.ui = ui; this.observer = observer;
        this.expectedAttachment = expectedAttachment;
    }

    static String inspect(Context context) {
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null || !context.getPackageManager().hasSystemFeature("android.hardware.usb.host"))
            return "This phone does not expose USB host support.";
        UsbDevice camera = null;
        boolean sony = false;
        for (UsbDevice d : manager.getDeviceList().values()) {
            if (d.getVendorId() == CameraProfile.SONY_VENDOR) sony = true;
            if (!videoCamera(d)) continue;
            if (camera != null) return "Multiple USB cameras detected. Connect only the camera you want to use.";
            camera = d;
        }
        if (camera != null) return CameraProfile.forVendor(camera.getVendorId()).label() +
            " USB video interface detected. Camera permission: " +
            (manager.hasPermission(camera) ? "granted." : "not yet granted.");
        if (sony) return "Sony detected without a USB video interface. Select USB Streaming, not PC Remote or file transfer.";
        return "No USB video interface detected. Check the data cable, USB host role, and USB Streaming or Webcam mode.";
    }

    String timeoutMessage() { return stage + " No usable frame arrived. Reconnect and retry."; }

    @Override public boolean create(int width, int height, int fps, int rotation) {
        return width == StreamPolicy.WIDTH && height == StreamPolicy.HEIGHT && fps == StreamPolicy.FPS;
    }
    @Override public OrientationConfig getOrientationConfig() {
        return new OrientationConfig(0, false, OrientationForced.LANDSCAPE);
    }
    @Override public boolean isRunning() { return running; }

    private static boolean videoCamera(UsbDevice device) {
        if (device.getDeviceClass() == UsbConstants.USB_CLASS_VIDEO) return true;
        for (int i = 0; i < device.getInterfaceCount(); ++i)
            if (device.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_VIDEO) return true;
        return false;
    }

    private static UsbPreviewLifecycle.Attachment identity(UsbDevice device) {
        return device == null ? null : new UsbPreviewLifecycle.Attachment(
            device.getDeviceName(), device.getDeviceId(), device.getVendorId(), device.getProductId());
    }

    private static UsbDevice soleVideoDevice(Context context) {
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null) return null;
        UsbDevice sole = null;
        for (UsbDevice candidate : manager.getDeviceList().values()) {
            if (!videoCamera(candidate)) continue;
            if (sole != null) return null;
            sole = candidate;
        }
        return sole;
    }

    private UsbDevice soleVideoDevice() { return soleVideoDevice(context); }

    private static CameraRecovery.Identity recoveryIdentity(UsbDevice d) {
        return d == null ? null : new CameraRecovery.Identity(d.getDeviceName(), d.getDeviceId(), d.getVendorId(), d.getProductId());
    }

    private static boolean usbAudioCapture(UsbDevice d) {
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            // UAC AudioStreaming interface subclass 2; exclude control status
            // interrupt endpoints and playback-only devices.
            if (f.getInterfaceClass() != UsbConstants.USB_CLASS_AUDIO || f.getInterfaceSubclass() != 2) continue;
            for (int j = 0; j < f.getEndpointCount(); j++) {
                UsbEndpoint e = f.getEndpoint(j);
                if (e.getDirection() == UsbConstants.USB_DIR_IN && e.getType() == UsbConstants.USB_ENDPOINT_XFER_ISOC
                    && (e.getAttributes() & 0x30) == 0) return true; // data, not explicit/implicit feedback
            }
        }
        return false;
    }

    static UsbCaptureTopology.Presented cameraMicrophoneTopology(Context context, CameraRecovery.Identity expected) {
        if (expected == null) return null;
        try {
            UsbManager manager = context.getSystemService(UsbManager.class);
            if (manager == null) return null;
            List<UsbCaptureTopology.Device> devices = new ArrayList<>();
            for (UsbDevice d : manager.getDeviceList().values())
                devices.add(new UsbCaptureTopology.Device(recoveryIdentity(d), videoCamera(d), usbAudioCapture(d)));
            return UsbCaptureTopology.presented(devices, expected);
        } catch (RuntimeException ignored) { return null; }
    }

    static CameraRecovery.Identity soleCamera(Context context) {
        try {
            UsbDevice d = soleVideoDevice(context);
            return recoveryIdentity(d);
        } catch (RuntimeException ignored) { return null; }
    }

    static boolean hasPermission(Context context, CameraRecovery.Identity expected) {
        try {
            UsbDevice actual=soleVideoDevice(context); UsbManager manager=context.getSystemService(UsbManager.class);
            return expected!=null && actual!=null && expected.equals(recoveryIdentity(actual)) && manager!=null && manager.hasPermission(actual);
        } catch(RuntimeException ignored){return false;}
    }

    @Override synchronized boolean readyNow() {
        try {
            UsbDevice d = soleVideoDevice();
            return running && lifecycle != null && lifecycle.stillReady(identity(d), permitted(d));
        } catch (RuntimeException ignored) { return false; }
    }

    private boolean permitted(UsbDevice device) {
        UsbManager manager = context.getSystemService(UsbManager.class);
        return device != null && manager != null && manager.hasPermission(device);
    }

    @Override public synchronized void start(SurfaceTexture texture) {
        if (running) return;
        setSurfaceTexture(texture);
        texture.setDefaultBufferSize(StreamPolicy.WIDTH, StreamPolicy.HEIGHT);
        Surface sessionPipe = new Surface(texture);
        pipe = sessionPipe;
        UVCUtils.init(context); // Explicit initialization required by the existing Sony SDK.
        CameraHelper h = new CameraHelper();
        running = true;
        helper = h;
        UsbPreviewLifecycle attempt = new UsbPreviewLifecycle();
        lifecycle = attempt;
        stage = inspect(context);
        observer.waiting(stage);
        ICameraHelper.StateCallback callback = new ICameraHelper.StateCallback() {
            private CameraProfile.ModeAttempt modeAttempt;
            private boolean surfaceAttached;
            // Pinned CameraHelper delivers state callbacks on its main Handler. The raw
            // frame callback is a native producer thread; post its admission below.
            boolean owns() { return helper == h && running && lifecycle == attempt; }
            void notifyLost(String message) { notifyLost(message, false); }
            void notifyLost(String message, boolean permissionDenied) {
                // RootEncoder release may join its worker; do not invoke observer reset
                // while holding our monitor. Close the gate first, then notify on UI.
                ui.post(() -> {
                    synchronized (UsbCameraSource.this) {
                        if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.CLOSED) return;
                    }
                    if (permissionDenied) observer.permissionDenied(message);
                    else observer.lost(message);
                });
            }
            void unavailable(String message) {
                if (owns() && attempt.close()) notifyLost(message);
            }
            boolean admitted(UsbPreviewLifecycle.Decision decision) {
                if (decision == UsbPreviewLifecycle.Decision.ABORT && owns()) {
                    notifyLost("USB attachment or permission changed; reconnect one camera and tap Connect source.");
                }
                return decision == UsbPreviewLifecycle.Decision.ADVANCE;
            }
            // Both independent witnesses use exactly the same one-shot gate.
            // No raw callback or SurfaceTexture poll can be used after a stop,
            // detach, changed permission, replacement helper, or ambiguous USB inventory.
            void admitFrame(UsbDevice d, CameraProfile profile, Size real, int epoch, String evidence) {
                synchronized (UsbCameraSource.this) {
                    if (!owns() || modeAttempt == null || !modeAttempt.accepts(epoch)) return;
                    UsbDevice current = soleVideoDevice();
                    if (!admitted(attempt.firstFrame(identity(d), identity(current), permitted(current)))) return;
                    try { h.setFrameCallback(null, UVCCamera.PIXEL_FORMAT_RAW); }
                    catch (RuntimeException ignored) { /* The admission gate is already closed. */ }
                }
                observer.ready(profile.label() + " USB frame received (" + evidence + "): " + real.width + "x" + real.height + " at " + real.fps + " fps (library mode); output 720p30.");
            }
            void watchSurfaceFrames(UsbDevice d, CameraProfile profile, Size real, int epoch, PreviewFrameEvidence evidence) {
                if (evidence == null) return;
                // RootEncoder owns updateTexImage() and its frame listener.
                // Read only the current input texture's timestamp. Re-rendering
                // a still image cannot advance this producer timestamp.
                ui.postDelayed(new Runnable() {
                    @Override public void run() {
                        boolean usable;
                        synchronized (UsbCameraSource.this) {
                            if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.WAITING_FRAME || !modeAttempt.accepts(epoch)) return;
                            try {
                                if (texture.isReleased()) return;
                                usable = evidence.observe(texture.getTimestamp());
                            } catch (RuntimeException ignored) { return; } // raw callback/timeout still applies
                            if (!usable) { ui.postDelayed(this, 150); return; }
                        }
                        admitFrame(d, profile, real, epoch, "advancing preview frames");
                    }
                }, 150);
            }
            @Override public void onAttach(UsbDevice d) {
                synchronized (UsbCameraSource.this) {
                    if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.SCANNING || !videoCamera(d)) return;
                    UsbDevice live = soleVideoDevice();
                    if (expectedAttachment != null && (live == null || !expectedAttachment.equals(recoveryIdentity(live)))) {
                        unavailable("USB attachment changed before opening; retrying the sole camera."); return;
                    }
                    if (!attempt.select(identity(d), identity(live))) {
                        stage = inspect(context);
                        observer.waiting(stage);
                        return;
                    }
                    stage = CameraProfile.forVendor(live.getVendorId()).label() + " USB video detected; waiting for USB permission/device open.";
                    observer.waiting(stage);
                    try { h.selectDevice(live); }
                    catch (RuntimeException ignored) { unavailable("Could not request USB camera access."); }
                }
            }
            @Override public void onDeviceOpen(UsbDevice d, boolean first) {
                synchronized (UsbCameraSource.this) {
                    if (!owns()) return;
                    UsbDevice live = soleVideoDevice();
                    if (!admitted(attempt.deviceOpen(identity(d), identity(live), permitted(live)))) return;
                    CameraProfile profile = CameraProfile.forVendor(d.getVendorId());
                    stage = "USB device opened; requesting " + profile.width() + "×" + profile.height() + " at 30 fps MJPEG.";
                    observer.waiting(stage);
                    try { h.openCamera(new Size(UVCCamera.UVC_VS_FRAME_MJPEG, profile.width(),
                        profile.height(), StreamPolicy.FPS, Collections.singletonList(StreamPolicy.FPS))); }
                    catch (RuntimeException ignored) { unavailable("Could not open the camera in MJPEG mode."); }
                }
            }
            @Override public void onCameraOpen(UsbDevice d) {
                synchronized (UsbCameraSource.this) {
                    if (!owns()) return;
                    UsbDevice live = soleVideoDevice();
                    if (!admitted(attempt.cameraOpen(identity(d), identity(live), permitted(live)))) return;
                    try {
                        CameraProfile profile = CameraProfile.forVendor(d.getVendorId());
                        Size real = h.getPreviewSize();
                        // The pinned UVC implementation exposes real descriptors only after USB open.
                        // It can fall back from our initial requested mode to an arbitrary default.
                        // Negotiate against this new attachment, never carry the last camera's mode.
                        List<CameraProfile.Mode> modes = new ArrayList<>();
                        List<Size> supported = h.getSupportedSizeList();
                        if (supported != null) for (Size size : supported) {
                            if (size == null || size.type != UVCCamera.UVC_VS_FRAME_MJPEG) continue;
                            if (size.fps == StreamPolicy.FPS || (size.fpsList != null && size.fpsList.contains(StreamPolicy.FPS))) {
                                CameraProfile.Mode candidate = new CameraProfile.Mode(size.width, size.height, StreamPolicy.FPS);
                                if (candidate.safe()) modes.add(candidate);
                            }
                        }
                        if (supported != null && !supported.isEmpty() && modes.isEmpty()) {
                            unavailable("This USB camera advertises no supported landscape MJPEG 30 fps mode."); return;
                        }
                        CameraProfile.Mode opened = mode(real);
                        CameraProfile.Plan plan = profile.plan(modes, opened);
                        if (plan == null) {
                            unavailable("No supported landscape MJPEG 30 fps mode for this USB camera."); return;
                        }
                        modeAttempt = new CameraProfile.ModeAttempt(plan);
                        configureMode(d, profile, real);
                    } catch (RuntimeException ignored) {
                        unavailable("USB preview setup failed. Reconnect the camera in USB Streaming or Webcam mode.");
                    }
                }
            }
            // The helper serializes stop/size/start on its own async handler.
            // Read back the exact negotiated mode before attaching any new witness.
            void configureMode(UsbDevice d, CameraProfile profile, Size real) {
                int epoch = modeAttempt.epoch();
                CameraProfile.Mode selected = modeAttempt.current();
                if (selected.equals(mode(real))) { startFrames(d, profile, real, epoch); return; }
                stage = "Negotiating this USB camera's advertised " + selected.width() + "×" + selected.height() + " MJPEG mode.";
                observer.waiting(stage);
                h.setPreviewSize(new Size(UVCCamera.UVC_VS_FRAME_MJPEG, selected.width(), selected.height(),
                    selected.fps(), Collections.singletonList(selected.fps())));
                long until = SystemClock.elapsedRealtime() + 2_000;
                ui.post(new Runnable() {
                    @Override public void run() {
                        synchronized (UsbCameraSource.this) {
                            if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.WAITING_FRAME || !modeAttempt.accepts(epoch)) return;
                            UsbDevice current = soleVideoDevice();
                            if (!identity(d).equals(identity(current)) || !permitted(current)) {
                                unavailable("USB attachment or permission changed during mode negotiation."); return;
                            }
                            Size reported;
                            try { reported = h.getPreviewSize(); }
                            catch (RuntimeException ignored) { unavailable("USB mode readback failed."); return; }
                            if (selected.equals(mode(reported))) { startFrames(d, profile, reported, epoch); return; }
                            if (SystemClock.elapsedRealtime() >= until) {
                                unavailable("USB camera did not accept its advertised landscape mode."); return;
                            }
                            ui.postDelayed(this, 100);
                        }
                    }
                });
            }

            CameraProfile.Mode mode(Size size) {
                return size == null || size.type != UVCCamera.UVC_VS_FRAME_MJPEG ? null
                    : new CameraProfile.Mode(size.width, size.height, size.fps);
            }
            void startFrames(UsbDevice d, CameraProfile profile, Size real, int epoch) {
                try {
                    stage = "USB camera opened; waiting for actual MJPEG frames or advancing preview images.";
                    observer.waiting(stage);
                    PreviewFrameEvidence previewEvidence = null;
                    try {
                        if (!texture.isReleased()) previewEvidence = new PreviewFrameEvidence(texture.getTimestamp());
                    } catch (RuntimeException ignored) { /* The native callback remains available. */ }
                    if (!surfaceAttached) { h.addSurface(sessionPipe, false); surfaceAttached = true; }
                    AtomicBoolean firstFrameQueued = new AtomicBoolean();
                    try {
                        h.setFrameCallback(buffer -> {
                            if (buffer == null || !buffer.hasRemaining() || !firstFrameQueued.compareAndSet(false, true)) return;
                            ui.post(() -> admitFrame(d, profile, real, epoch, "native frame callback"));
                        }, UVCCamera.PIXEL_FORMAT_RAW);
                    } catch (RuntimeException ignored) {
                        // Some helpers don't expose raw callbacks; actual advancing frames still required.
                    }
                    h.startPreview();
                    watchSurfaceFrames(d, profile, real, epoch, previewEvidence);
                    ui.postDelayed(() -> {
                        synchronized (UsbCameraSource.this) {
                            if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.WAITING_FRAME || !modeAttempt.accepts(epoch)) return;
                            UsbDevice current = soleVideoDevice();
                            if (!identity(d).equals(identity(current)) || !permitted(current)) {
                                unavailable("USB attachment or permission changed while waiting for frames."); return;
                            }
                            if (!modeAttempt.advance()) return; // existing session timeout handles final failure
                            try {
                                // Fence old callback/poll before queueing stop and reconfiguration.
                                h.setFrameCallback(null, UVCCamera.PIXEL_FORMAT_RAW);
                                h.stopPreview();
                                configureMode(d, profile, null);
                            } catch (RuntimeException ignored) { unavailable("USB fallback preview mode failed."); }
                        }
                    }, 4_000);
                } catch (RuntimeException ignored) { unavailable("USB camera preview setup failed."); }
            }

            void loss(UsbDevice d, String message) {
                synchronized (UsbCameraSource.this) {
                    // Close synchronously on the state callback queue. A previously queued
                    // raw-frame callback cannot promote a detached or cancelled session.
                    if (owns() && attempt.fail(identity(d))) notifyLost(message);
                }
            }
            @Override public void onCameraClose(UsbDevice d) { loss(d, "USB camera closed."); }
            @Override public void onDeviceClose(UsbDevice d) { loss(d, "USB camera connection closed."); }
            @Override public void onDetach(UsbDevice d) { loss(d, "USB camera unplugged."); }
            @Override public void onCancel(UsbDevice d) {
                synchronized (UsbCameraSource.this) {
                    if (owns() && attempt.fail(identity(d))) notifyLost("USB camera permission not granted.", true);
                }
            }
            @Override public void onError(UsbDevice d, CameraException e) {
                int code = e.getCode();
                loss(d, code == CameraException.CAMERA_OPEN_ERROR_BUSY
                    ? "USB camera is busy (code 2); close other camera apps and reconnect the hub."
                    : code == CameraException.CAMERA_OPEN_ERROR_UNKNOWN
                    ? "USB camera setup failed (code 1); check camera USB Streaming / Webcam mode and the hub."
                    : stage + " USB library error code " + code + ".");
            }
        };
        try { h.setStateCallback(callback); }
        catch (RuntimeException ignored) {
            attempt.close();
            ui.post(() -> {
                synchronized (UsbCameraSource.this) {
                    if (helper != h || !running || lifecycle != attempt) return;
                }
                observer.lost("Could not watch for USB camera.");
            });
            return;
        }
        ui.post(new Runnable() {
            @Override public void run() {
                synchronized (UsbCameraSource.this) {
                    if (helper != h || !running || lifecycle != attempt ||
                        attempt.stage() != UsbPreviewLifecycle.Stage.SCANNING) return;
                    UsbDevice live = soleVideoDevice();
                    if (live != null) callback.onAttach(live);
                    if (attempt.stage() == UsbPreviewLifecycle.Stage.SCANNING) {
                        stage = inspect(context);
                        observer.waiting(stage);
                        ui.postDelayed(this, 1000);
                    }
                }
            }
        });
    }
    @Override public synchronized void stop() {
        running = false;
        if (lifecycle != null) lifecycle.close();
        lifecycle = null;
        CameraHelper h = helper; helper = null;
        Surface owned = pipe; pipe = null;
        if (h != null) {
            try { h.setStateCallback(null); } catch (RuntimeException ignored) {}
            try { h.setFrameCallback(null, UVCCamera.PIXEL_FORMAT_RAW); } catch (RuntimeException ignored) {}
            if (owned != null) try { h.removeSurface(owned); } catch (RuntimeException ignored) {}
            try { h.release(); } catch (RuntimeException ignored) {}
        }
        if (owned != null) owned.release();
    }
    @Override public void release() { stop(); }
}
