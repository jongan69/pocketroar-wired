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
    private final CameraRecovery.Identity expectedIdentity;
    private volatile CameraRecovery.Identity identity;
    private volatile CameraHelper helper;
    private volatile boolean running;
    private volatile int selected = -1;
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
        selected = -1;
        identity = null;
        stage = inspect(context);
        observer.waiting(stage);
        ICameraHelper.StateCallback callback = new ICameraHelper.StateCallback() {
            private final AtomicBoolean firstFrame = new AtomicBoolean();
            boolean current(UsbDevice d) { return helper == h && running && d.getDeviceId() == selected; }
            void unavailable(String message) {
                ui.post(() -> { if (helper == h && running) observer.lost(message); });
            }
            @Override public void onAttach(UsbDevice d) {
                if (helper != h || !running || !videoCamera(d) || selected != -1) return;
                UsbManager manager = context.getSystemService(UsbManager.class);
                if (manager == null) return;
                int count = 0;
                for (UsbDevice candidate : manager.getDeviceList().values()) {
                    if (videoCamera(candidate)) count++;
                }
                if (count != 1) {
                    stage = inspect(context);
                    observer.waiting(stage);
                    return;
                }
                if (expectedIdentity != null && !expectedIdentity.matches(d.getVendorId(),d.getProductId())) return;
                identity = new CameraRecovery.Identity(d.getVendorId(),d.getProductId());
                selected = d.getDeviceId();
                stage = CameraProfile.forVendor(d.getVendorId()).label() + " USB video detected; waiting for USB permission/device open.";
                ui.post(() -> { if (current(d)) observer.waiting(stage); });
                h.selectDevice(d);
            }
            @Override public void onDeviceOpen(UsbDevice d, boolean first) {
                if (!current(d)) return;
                CameraProfile profile = CameraProfile.forVendor(d.getVendorId());
                stage = "USB device opened; requesting " + profile.width() + "×" + profile.height() + " at 30 fps MJPEG.";
                observer.waiting(stage);
                h.openCamera(new Size(UVCCamera.UVC_VS_FRAME_MJPEG, profile.width(),
                    profile.height(), StreamPolicy.FPS, Collections.singletonList(StreamPolicy.FPS)));
            }
            @Override public void onCameraOpen(UsbDevice d) {
                if (!current(d)) return;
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
                    // Prove one actual USB frame. Remove the CPU-side callback after this;
                    // subsequent video stays on the input surface.
                    h.setFrameCallback(buffer -> {
                        if (buffer == null || !buffer.hasRemaining() || !firstFrame.compareAndSet(false, true)) return;
                        ui.post(() -> {
                            if (!current(d)) return;
                            h.setFrameCallback(null, UVCCamera.PIXEL_FORMAT_RAW);
                            observer.ready(profile.label() + " USB frame received: " + real.width + "×" + real.height + " at " + real.fps + " fps (negotiated); output 720p30.");
                        });
                    }, UVCCamera.PIXEL_FORMAT_RAW);
                    h.startPreview();
                } catch (RuntimeException ignored) {
                    unavailable("USB preview setup failed. Reconnect the camera in USB Streaming or Webcam mode.");
                }
            }
            @Override public void onCameraClose(UsbDevice d) { if (current(d)) unavailable("USB camera closed."); }
            @Override public void onDeviceClose(UsbDevice d) { if (current(d)) unavailable("USB camera connection closed."); }
            @Override public void onDetach(UsbDevice d) { if (current(d)) unavailable("USB camera unplugged."); }
            @Override public void onCancel(UsbDevice d) { if (current(d)) unavailable("USB camera permission not granted."); }
            @Override public void onError(UsbDevice d, CameraException e) {
                if (current(d)) unavailable(stage + " USB library error code " + e.getCode() + ".");
            }
        };
        h.setStateCallback(callback);
        // The camera may already be attached before the library registers its callback.
        // The bounded scan is only a fallback for missed attach events.
        ui.post(new Runnable() {
            @Override public void run() {
                if (helper != h || !running || selected != -1) return;
                UsbManager manager = context.getSystemService(UsbManager.class);
                if (manager != null) for (UsbDevice d : manager.getDeviceList().values()) callback.onAttach(d);
                if (selected == -1) {
                    stage = inspect(context);
                    observer.waiting(stage);
                    ui.postDelayed(this, 1000);
                }
            }
        });
    }
    @Override public synchronized void stop() {
        running = false;
        selected = -1;
        CameraHelper h = helper; helper = null;
        Surface owned = pipe; pipe = null;
        if (h != null) {
            try { h.setStateCallback(null); } catch (RuntimeException ignored) {}
            if (owned != null) try { h.removeSurface(owned); } catch (RuntimeException ignored) {}
            try { h.release(); } catch (RuntimeException ignored) {}
        }
        if (owned != null) owned.release();
    }
    @Override public void release() { stop(); }
}
