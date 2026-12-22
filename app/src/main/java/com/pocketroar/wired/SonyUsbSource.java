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
final class SonyUsbSource extends VideoSource {
    interface Observer {
        void waiting(String status);
        void ready(int width, int height, int fps);
        void lost(String status);
    }
    private static final int SONY_VENDOR = 0x054c;
    private final Handler ui;
    private final Context context;
    private volatile String stage = "No Sony USB device detected.";
    private final Observer observer;
    private volatile CameraHelper helper;
    private volatile boolean running;
    private volatile int selected = -1;
    private Surface pipe;

    SonyUsbSource(Context context, Handler ui, Observer observer) {
        this.context = context.getApplicationContext(); this.ui = ui; this.observer = observer;
    }

    static String inspect(Context context) {
        UsbManager manager = context.getSystemService(UsbManager.class);
        if (manager == null || !context.getPackageManager().hasSystemFeature("android.hardware.usb.host"))
            return "This phone does not expose USB host support.";
        boolean sony = false;
        for (UsbDevice d : manager.getDeviceList().values()) {
            if (sonyCamera(d)) return "Sony USB video interface detected. Camera permission: " +
                (manager.hasPermission(d) ? "granted." : "not yet granted.");
            if (d.getVendorId() == SONY_VENDOR) sony = true;
        }
        if (sony) return "Sony detected without a USB video interface. Select USB Streaming on the camera, not PC Remote or file transfer.";
        return "No Sony USB device detected by Android. Check the data cable, phone USB host role, and camera USB Streaming mode.";
    }

    String timeoutMessage() { return stage + " No usable frame arrived. Reconnect and retry."; }

    @Override public boolean create(int width, int height, int fps, int rotation) {
        return width == StreamPolicy.WIDTH && height == StreamPolicy.HEIGHT && fps == StreamPolicy.FPS;
    }
    @Override public OrientationConfig getOrientationConfig() {
        return new OrientationConfig(0, false, OrientationForced.LANDSCAPE);
    }
    @Override public boolean isRunning() { return running; }

    private static boolean sonyCamera(UsbDevice device) {
        if (device.getVendorId() != SONY_VENDOR) return false;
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
        stage = inspect(context);
        observer.waiting(stage);
        ICameraHelper.StateCallback callback = new ICameraHelper.StateCallback() {
            private final AtomicBoolean firstFrame = new AtomicBoolean();
            boolean current(UsbDevice d) { return helper == h && running && d.getDeviceId() == selected; }
            void unavailable(String message) {
                ui.post(() -> { if (helper == h && running) observer.lost(message); });
            }
            @Override public void onAttach(UsbDevice d) {
                if (helper != h || !running || !sonyCamera(d) || selected != -1) return;
                selected = d.getDeviceId();
                stage = "Sony USB video detected; waiting for USB permission/device open.";
                ui.post(() -> { if (current(d)) observer.waiting(stage); });
                h.selectDevice(d);
            }
            @Override public void onDeviceOpen(UsbDevice d, boolean first) {
                if (!current(d)) return;
                stage = "USB device opened; negotiating Sony 720p30 MJPEG.";
                observer.waiting(stage);
                h.openCamera(new Size(UVCCamera.UVC_VS_FRAME_MJPEG, StreamPolicy.WIDTH,
                    StreamPolicy.HEIGHT, StreamPolicy.FPS, Collections.singletonList(StreamPolicy.FPS)));
            }
            @Override public void onCameraOpen(UsbDevice d) {
                if (!current(d)) return;
                try {
                    stage = "USB camera opened; waiting for actual MJPEG frames.";
                    observer.waiting(stage);
                    Size real = h.getPreviewSize();
                    if (real == null || real.width != StreamPolicy.WIDTH || real.height != StreamPolicy.HEIGHT
                            || real.fps != StreamPolicy.FPS) {
                        unavailable("The Sony did not negotiate 1280×720 at 30 fps. Check USB Streaming mode.");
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
                            observer.ready(real.width, real.height, real.fps);
                        });
                    }, UVCCamera.PIXEL_FORMAT_RAW);
                    h.startPreview();
                } catch (RuntimeException ignored) {
                    unavailable("USB preview setup failed. Reconnect the Sony in USB Streaming mode.");
                }
            }
            @Override public void onCameraClose(UsbDevice d) { if (current(d)) unavailable("Sony camera closed."); }
            @Override public void onDeviceClose(UsbDevice d) { if (current(d)) unavailable("Sony USB connection closed."); }
            @Override public void onDetach(UsbDevice d) { if (current(d)) unavailable("Sony cable unplugged."); }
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
