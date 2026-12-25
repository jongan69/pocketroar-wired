package com.pocketroar.wired;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.view.Surface;
import com.herohan.uvcapp.CameraHelper;
import com.herohan.uvcapp.CameraException;
import com.herohan.uvcapp.ICameraHelper;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.OrientationForced;
import com.pedro.encoder.input.sources.video.VideoSource;
import com.serenegiant.usb.Size;
import com.serenegiant.usb.UVCCamera;
import com.serenegiant.utils.UVCUtils;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

// One camera session; the UVC library renders onto the shared encoder/preview input Surface.
final class UsbCameraSource extends VideoSource {
    interface Observer {
        void waiting(String status);
        void ready(String message);
        void lost(String status);
    }
    private final Handler ui;
    private final Context context;
    private volatile String stage = "No USB camera detected.";
    private final Observer observer;
    private final CameraRecovery.Identity expectedModel;
    private volatile CameraHelper helper;
    private volatile boolean running;
    private UsbPreviewLifecycle lifecycle;
    private Surface pipe;

    UsbCameraSource(Context context, Handler ui, Observer observer) {
        this(context, ui, observer, null);
    }
    UsbCameraSource(Context context, Handler ui, Observer observer, CameraRecovery.Identity expectedModel) {
        this.context = context.getApplicationContext(); this.ui = ui; this.observer = observer;
        this.expectedModel = expectedModel;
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

    static CameraRecovery.Identity soleCamera(Context context) {
        try {
            UsbDevice d = soleVideoDevice(context);
            return d == null ? null : new CameraRecovery.Identity(d.getVendorId(), d.getProductId());
        } catch (RuntimeException ignored) { return null; }
    }

    synchronized boolean readyNow() {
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
            private final AtomicBoolean firstFrameQueued = new AtomicBoolean();
            // Pinned CameraHelper delivers state callbacks on its main Handler. The raw
            // frame callback is a native producer thread; post its admission below.
            boolean owns() { return helper == h && running && lifecycle == attempt; }
            void notifyLost(String message) {
                // RootEncoder release may join its worker; do not invoke observer reset
                // while holding our monitor. Close the gate first, then notify on UI.
                ui.post(() -> {
                    synchronized (UsbCameraSource.this) {
                        if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.CLOSED) return;
                    }
                    observer.lost(message);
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
            void admitFrame(UsbDevice d, CameraProfile profile, Size real, String evidence) {
                synchronized (UsbCameraSource.this) {
                    if (!owns()) return;
                    UsbDevice current = soleVideoDevice();
                    if (!admitted(attempt.firstFrame(identity(d), identity(current), permitted(current)))) return;
                    try { h.setFrameCallback(null, UVCCamera.PIXEL_FORMAT_RAW); }
                    catch (RuntimeException ignored) { /* The admission gate is already closed. */ }
                }
                observer.ready(profile.label() + " USB frame received (" + evidence + "): " + real.width + "x" + real.height + " at " + real.fps + " fps (library mode); output 720p30.");
            }
            void watchSurfaceFrames(UsbDevice d, CameraProfile profile, Size real, PreviewFrameEvidence evidence) {
                if (evidence == null) return;
                // RootEncoder owns updateTexImage() and its frame listener.
                // Read only the current input texture's timestamp. Re-rendering
                // a still image cannot advance this producer timestamp.
                ui.postDelayed(new Runnable() {
                    @Override public void run() {
                        boolean usable;
                        synchronized (UsbCameraSource.this) {
                            if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.WAITING_FRAME) return;
                            try {
                                if (texture.isReleased()) return;
                                usable = evidence.observe(texture.getTimestamp());
                            } catch (RuntimeException ignored) { return; } // raw callback/timeout still applies
                            if (!usable) { ui.postDelayed(this, 150); return; }
                        }
                        admitFrame(d, profile, real, "advancing preview frames");
                    }
                }, 150);
            }
            @Override public void onAttach(UsbDevice d) {
                synchronized (UsbCameraSource.this) {
                    if (!owns() || attempt.stage() != UsbPreviewLifecycle.Stage.SCANNING || !videoCamera(d)) return;
                    UsbDevice live = soleVideoDevice();
                    if (expectedModel != null && (live == null || !expectedModel.matches(live.getVendorId(), live.getProductId()))) return;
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
                        stage = "USB camera opened; waiting for actual MJPEG frames or advancing preview images.";
                        observer.waiting(stage);
                        Size real = h.getPreviewSize();
                        CameraProfile profile = CameraProfile.forVendor(d.getVendorId());
                        if (real == null || real.type != UVCCamera.UVC_VS_FRAME_MJPEG ||
                            !profile.matches(real.width, real.height, real.fps)) {
                            unavailable("USB camera library did not report the requested landscape MJPEG mode. Check camera USB settings.");
                            return;
                        }
                        PreviewFrameEvidence previewEvidence = null;
                        try {
                            if (!texture.isReleased()) previewEvidence = new PreviewFrameEvidence(texture.getTimestamp());
                        } catch (RuntimeException ignored) { /* The native callback remains available. */ }
                        h.addSurface(sessionPipe, false);
                        try {
                            h.setFrameCallback(buffer -> {
                                if (buffer == null || !buffer.hasRemaining() || !firstFrameQueued.compareAndSet(false, true)) return;
                                ui.post(() -> admitFrame(d, profile, real, "native frame callback"));
                            }, UVCCamera.PIXEL_FORMAT_RAW);
                        } catch (RuntimeException ignored) {
                            // Some UVC helpers deliver surface frames but do not
                            // support raw callbacks. Still require real frame evidence.
                        }
                        h.startPreview();
                        watchSurfaceFrames(d, profile, real, previewEvidence);
                    } catch (RuntimeException ignored) {
                        unavailable("USB preview setup failed. Reconnect the camera in USB Streaming or Webcam mode.");
                    }
                }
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
            @Override public void onCancel(UsbDevice d) { loss(d, "USB camera permission not granted."); }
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
