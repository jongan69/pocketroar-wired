package com.pocketroar.wired;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.SystemClock;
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
    private final CameraRecovery.Identity expectedIdentity;
    private volatile CameraRecovery.Identity identity;
    private volatile CameraHelper helper;
    private volatile boolean running;
    private static final long REOPEN_SETTLE_MS = 750;
    private static final long FIRST_FRAME_RETRY_MS = 4_000;
    private static volatile long lastReleaseRequestedAt = -REOPEN_SETTLE_MS;
    private UsbDevice selected;
    private UsbPreviewAttempt attempt;
    private Surface pipe;

    UsbCameraSource(Context context, Handler ui, Observer observer) {
        this(context,ui,observer,null);
    }
    UsbCameraSource(Context context, Handler ui, Observer observer, CameraRecovery.Identity expectedIdentity) {
        this.context = context.getApplicationContext(); this.ui = ui; this.observer = observer;
        this.expectedIdentity = expectedIdentity;
    }
    CameraRecovery.Identity identity() { return identity; }

    static CameraRecovery.Identity soleCamera(Context context) {
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null) return null;
        CameraRecovery.Identity found = null;
        for (UsbDevice device : manager.getDeviceList().values()) {
            if (!videoCamera(device)) continue;
            if (found != null) return null;
            found = new CameraRecovery.Identity(device.getVendorId(),device.getProductId());
        }
        return found;
    }

    static boolean cameraModelAbsent(Context context, CameraRecovery.Identity model) {
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null || model == null) return false;
        for (UsbDevice device : manager.getDeviceList().values())
            if (videoCamera(device) && model.matches(device.getVendorId(), device.getProductId())) return false;
        return true;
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

    synchronized String timeoutMessage() {
        if (attempt != null && attempt.waitingForFrame())
            return stage + " No frames arrived. Reconnect through the USB hub and confirm 720p30 USB Streaming (Sony) or Webcam mode (DJI).";
        return stage + " Tap Check USB connection, then Connect source.";
    }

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

    @Override public synchronized void start(SurfaceTexture texture) {
        if (running) return;
        setSurfaceTexture(texture);
        texture.setDefaultBufferSize(StreamPolicy.WIDTH, StreamPolicy.HEIGHT);
        pipe = new Surface(texture);
        running = true;
        identity = null;
        attempt = new UsbPreviewAttempt();
        beginAfterRelease(attempt, null);
    }

    private void beginAfterRelease(UsbPreviewAttempt session, UsbDevice retryDevice) {
        // CameraHelper.release queues native teardown; it is not a completion callback.
        // A short settle interval avoids an immediate competing USB open, without blocking UI.
        long delay = Math.max(0, REOPEN_SETTLE_MS - (SystemClock.uptimeMillis() - lastReleaseRequestedAt));
        if (delay > 0) {
            stage = "Resetting the USB preview…";
            ui.postDelayed(() -> startHelper(session, retryDevice), delay);
        } else ui.post(() -> startHelper(session, retryDevice));
    }

    private UsbDevice soleVideoDevice() {
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null) return null;
        UsbDevice found = null;
        for (UsbDevice candidate : manager.getDeviceList().values()) {
            if (!videoCamera(candidate)) continue;
            if (found != null) return null;
            found = candidate;
        }
        return found;
    }

    private static boolean sameDevice(UsbDevice first, UsbDevice second) {
        return first != null && second != null && first.equals(second)
            && first.getDeviceId() == second.getDeviceId()
            && first.getVendorId() == second.getVendorId()
            && first.getProductId() == second.getProductId();
    }

    private boolean permitted(UsbDevice device) {
        UsbManager manager = context.getSystemService(UsbManager.class);
        return manager != null && device != null && manager.hasPermission(device);
    }

    private synchronized void startHelper(UsbPreviewAttempt session, UsbDevice retryDevice) {
        if (!running || attempt != session || helper != null || pipe == null) return;
        if (retryDevice != null && (!sameDevice(retryDevice, soleVideoDevice()) || !permitted(retryDevice))) {
            observer.lost("USB camera or permission changed during preview recovery.");
            return;
        }
        final Surface sessionPipe = pipe;
        final CameraHelper h;
        try {
            UVCUtils.init(context); // Explicit initialization required by the existing Sony SDK.
            h = new CameraHelper();
        } catch (RuntimeException ignored) {
            observer.lost("Could not initialize USB camera. Check the USB connection.");
            return;
        }
        helper = h;
        selected = null;
        stage = inspect(context);
        observer.waiting(stage);
        ICameraHelper.StateCallback callback = new ICameraHelper.StateCallback() {
            private final AtomicBoolean frameQueued = new AtomicBoolean();
            boolean owns() { return helper == h && running && attempt == session; }
            boolean current(UsbDevice d) { return owns() && sameDevice(selected, d); }
            void unavailable(String message) {
                if (!session.close()) return;
                ui.post(() -> {
                    synchronized (UsbCameraSource.this) {
                        if (owns()) observer.lost(message);
                    }
                });
            }
            @Override public void onAttach(UsbDevice d) {
                synchronized (UsbCameraSource.this) {
                    if (!owns() || selected != null || !videoCamera(d)) return;
                    UsbDevice live = soleVideoDevice();
                    if (!sameDevice(d, live) || (retryDevice != null && !sameDevice(retryDevice, live))) {
                        stage = inspect(context);
                        observer.waiting(stage);
                        return;
                    }
                    if (expectedIdentity != null && !expectedIdentity.matches(live.getVendorId(), live.getProductId())) return;
                    if (!session.select()) return;
                    identity = new CameraRecovery.Identity(live.getVendorId(), live.getProductId());
                    selected = live;
                    stage = CameraProfile.forVendor(d.getVendorId()).label() + " USB video detected; waiting for USB permission/device open.";
                    observer.waiting(stage);
                    try { h.selectDevice(live); }
                    catch (RuntimeException ignored) { unavailable("Could not request USB camera access. Reconnect and try again."); }
                }
            }
            @Override public void onDeviceOpen(UsbDevice d, boolean first) {
                synchronized (UsbCameraSource.this) {
                    if (!current(d)) return;
                    if (!sameDevice(d, soleVideoDevice()) || !permitted(d)) {
                        unavailable("USB camera connection or permission changed before video opened.");
                        return;
                    }
                    if (!session.deviceOpened()) return;
                    CameraProfile profile = CameraProfile.forVendor(d.getVendorId());
                    stage = "USB device opened; requesting " + profile.width() + "×" + profile.height() + " at 30 fps MJPEG.";
                    observer.waiting(stage);
                    try {
                        h.openCamera(new Size(UVCCamera.UVC_VS_FRAME_MJPEG, profile.width(),
                            profile.height(), StreamPolicy.FPS, Collections.singletonList(StreamPolicy.FPS)));
                    } catch (RuntimeException ignored) { unavailable("Could not open the camera in MJPEG mode."); }
                }
            }
            @Override public void onCameraOpen(UsbDevice d) {
                synchronized (UsbCameraSource.this) {
                    if (!current(d)) return;
                    if (!sameDevice(d, soleVideoDevice()) || !permitted(d)) {
                        unavailable("USB camera connection or permission changed before the first frame.");
                        return;
                    }
                    if (!session.cameraOpened()) return;
                    try {
                        stage = "USB camera opened; waiting for actual MJPEG frames.";
                        observer.waiting(stage);
                        Size real = h.getPreviewSize();
                        CameraProfile profile = CameraProfile.forVendor(d.getVendorId());
                        if (real == null || !profile.matches(real.width, real.height, real.fps)) {
                            unavailable("USB camera did not negotiate the requested landscape MJPEG mode. Check camera USB settings.");
                            return;
                        }
                        h.addSurface(sessionPipe, false);
                        // Prove one real frame only; the rest stays on the native input surface.
                        h.setFrameCallback(buffer -> {
                            if (buffer == null || !buffer.hasRemaining() || !frameQueued.compareAndSet(false, true)) return;
                            ui.post(() -> {
                                synchronized (UsbCameraSource.this) {
                                    if (!current(d)) return;
                                    if (!sameDevice(d, soleVideoDevice()) || !permitted(d)) {
                                        unavailable("USB camera connection or permission changed before preview was ready.");
                                        return;
                                    }
                                    if (!session.firstFrame()) return;
                                    try { h.setFrameCallback(null, UVCCamera.PIXEL_FORMAT_RAW); }
                                    catch (RuntimeException ignored) { /* First-frame guard is already closed. */ }
                                    observer.ready(profile.label() + " USB frame received: " + real.width + "×" + real.height + " at " + real.fps + " fps (negotiated); output 720p30.");
                                }
                            });
                        }, UVCCamera.PIXEL_FORMAT_RAW);
                        h.startPreview();
                        ui.postDelayed(() -> retryPreview(d, false), FIRST_FRAME_RETRY_MS);
                    } catch (RuntimeException ignored) {
                        unavailable("USB preview setup failed. Reconnect the camera in USB Streaming or Webcam mode.");
                    }
                }
            }
            private boolean retryPreview(UsbDevice d, boolean openError) {
                synchronized (UsbCameraSource.this) {
                    // The compositor retries with a new input BufferQueue; a helper retry on
                    // this candidate could mistake frames queued by an old producer for fresh input.
                    if (expectedIdentity != null) return false;
                    if (!current(d) || frameQueued.get() || (!openError && !session.waitingForFrame())) return false;
                    boolean same = sameDevice(d, soleVideoDevice());
                    boolean granted = same && permitted(d);
                    if (!same || !granted) {
                        unavailable("USB camera or permission disappeared before the first frame. Check the cable, hub and camera USB mode.");
                        return true;
                    }
                    if (!session.retry(openError, same, granted)) return false;
                    helper = null; // Fence all old callbacks before native cleanup.
                    selected = null;
                    closeHelper(h, sessionPipe);
                    beginAfterRelease(session, d);
                    observer.waiting(stage);
                    return true;
                }
            }
            private void lostCurrent(UsbDevice d, String message) {
                synchronized (UsbCameraSource.this) {
                    if (current(d)) unavailable(message);
                }
            }
            @Override public void onCameraClose(UsbDevice d) { lostCurrent(d, "USB camera closed."); }
            @Override public void onDeviceClose(UsbDevice d) { lostCurrent(d, "USB camera connection closed."); }
            @Override public void onDetach(UsbDevice d) { lostCurrent(d, "USB camera unplugged."); }
            @Override public void onCancel(UsbDevice d) { lostCurrent(d, "USB camera permission not granted."); }
            @Override public void onError(UsbDevice d, CameraException e) {
                synchronized (UsbCameraSource.this) {
                    if (!current(d)) return;
                    int code = e.getCode();
                    if (code == CameraException.CAMERA_OPEN_ERROR_UNKNOWN || code == CameraException.CAMERA_OPEN_ERROR_BUSY) {
                        if (retryPreview(d, true)) return;
                        unavailable(code == CameraException.CAMERA_OPEN_ERROR_BUSY
                            ? "USB camera is busy (code 2). Close any other camera app, reconnect the hub and try again."
                            : "USB video was detected, but the camera would not open (code 1). Reconnect the hub and check camera USB Streaming or Webcam mode.");
                    } else unavailable(stage + " USB camera error code " + code + ".");
                }
            }
        };
        try { h.setStateCallback(callback); }
        catch (RuntimeException ignored) {
            observer.lost("Could not watch for the USB camera. Reconnect and try again.");
            return;
        }
        // Fallback for an already-attached camera or a missed attach event.
        ui.post(new Runnable() {
            @Override public void run() {
                synchronized (UsbCameraSource.this) {
                    if (helper != h || !running || selected != null) return;
                    UsbDevice live = soleVideoDevice();
                    if (live != null) callback.onAttach(live);
                    if (selected == null) {
                        stage = inspect(context);
                        observer.waiting(stage);
                        ui.postDelayed(this, 1000);
                    }
                }
            }
        });
    }

    private static void closeHelper(CameraHelper h, Surface owned) {
        if (h == null) return;
        try { h.setStateCallback(null); } catch (RuntimeException ignored) {}
        try { h.setFrameCallback(null, UVCCamera.PIXEL_FORMAT_RAW); } catch (RuntimeException ignored) {}
        if (owned != null) try { h.removeSurface(owned); } catch (RuntimeException ignored) {}
        try { h.stopPreview(); } catch (RuntimeException ignored) {}
        try { h.closeCamera(); } catch (RuntimeException ignored) {}
        lastReleaseRequestedAt = SystemClock.uptimeMillis();
        try { h.release(); } catch (RuntimeException ignored) {}
    }

    @Override public synchronized void stop() {
        running = false;
        selected = null;
        if (attempt != null) attempt.close();
        attempt = null;
        CameraHelper h = helper; helper = null;
        Surface owned = pipe; pipe = null;
        closeHelper(h, owned);
        if (owned != null) owned.release();
    }
    @Override public void release() { stop(); }
}
