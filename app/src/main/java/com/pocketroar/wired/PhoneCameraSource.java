package com.pocketroar.wired;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.util.Size;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.OrientationForced;
import com.pedro.encoder.input.sources.video.Camera2Source;
import com.pedro.encoder.input.video.CameraCallbacks;
import com.pedro.encoder.input.video.CameraHelper;
import java.util.ArrayList;

/** Built-in Camera2 input, with the same real-frame readiness semantics as USB. */
final class PhoneCameraSource extends CameraInputSource {
    private final Context context;
    private final Handler ui;
    private final Observer observer;
    private final StreamSourceChoice choice;
    private final StreamPolicy.Output output;
    private int sensorToPortrait = -1;
    private final Camera2Source camera;
    private final CameraHelper.Facing facing;
    private volatile int epoch;
    private volatile boolean running, ready;
    private StreamSourceChoice.CaptureSize inputSize;
    private int inputFps;

    PhoneCameraSource(Context context, Handler ui, Observer observer, StreamSourceChoice choice) {
        this(context, ui, observer, choice, StreamPolicy.Output.LANDSCAPE);
    }
    PhoneCameraSource(Context context, Handler ui, Observer observer, StreamSourceChoice choice, StreamPolicy.Output output) {
        if (!choice.phone()) throw new IllegalArgumentException("Select a phone camera");
        this.context = context.getApplicationContext(); this.ui = ui; this.observer = observer; this.choice = choice;
        this.output = java.util.Objects.requireNonNull(output);
        camera = new Camera2Source(this.context);
        facing = choice == StreamSourceChoice.PHONE_FRONT ? CameraHelper.Facing.FRONT : CameraHelper.Facing.BACK;
        // The pinned SDK defaults to back. switchCamera() before init/start changes
        // only the selected facing; it cannot open or restart an unseen camera.
        if (camera.getCameraFacing() != facing) camera.switchCamera();
    }

    private static int lens(StreamSourceChoice choice) {
        return choice == StreamSourceChoice.PHONE_FRONT ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
    }
    static boolean available(Context context, StreamSourceChoice choice) {
        if (!choice.phone()) return false;
        try {
            CameraManager manager = context.getSystemService(CameraManager.class);
            if (manager == null) return false;
            for (String id : manager.getCameraIdList()) {
                Integer actual = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (actual != null && actual == lens(choice)) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }
    private boolean permission() { return context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED; }
    private boolean actualSelectedCamera() {
        try {
            CameraManager manager = context.getSystemService(CameraManager.class);
            String id = camera.getCurrentCameraId();
            if (manager == null || id == null || !camera.isRunning() || camera.getCameraFacing() != facing) return false;
            CameraCharacteristics characteristics = manager.getCameraCharacteristics(id);
            Integer actual = characteristics.get(CameraCharacteristics.LENS_FACING);
            Integer actualSensor = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
            return actual != null && actual == lens(choice) && actualSensor != null && actualSensor == sensorToPortrait;
        } catch (Exception ignored) { return false; }
    }
    @Override public boolean create(int width, int height, int fps, int rotation) {
        if (!output.acceptsBaseSource(width, height, fps, rotation)
                || !permission() || !available(context, choice)) return false;
        try {
            CameraManager manager = context.getSystemService(CameraManager.class);
            if (manager == null) return false;
            sensorToPortrait = -1;
            // Camera2Source selects its facing before start; use that camera's sensor orientation.
            // First-frame admission independently checks the opened camera actually agrees.
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics c = manager.getCameraCharacteristics(id);
                Integer selectedLens = c.get(CameraCharacteristics.LENS_FACING);
                Integer orientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                if (selectedLens != null && selectedLens == lens(choice) && orientation != null) {
                    sensorToPortrait = orientation; break;
                }
            }
            if (!PhoneOutputRotation.supported(sensorToPortrait)) return false;
            var sizes = new ArrayList<StreamSourceChoice.CaptureSize>();
            for (Size size : camera.getCameraResolutions(facing)) sizes.add(new StreamSourceChoice.CaptureSize(size.getWidth(), size.getHeight()));
            inputSize = StreamSourceChoice.captureSize(sizes);
            if (inputSize == null) return false;
            inputFps = fps;
            try {
                int maxFps = camera.getMaxSupportedFps(new Size(inputSize.width(), inputSize.height()), facing);
                if (maxFps > 0) inputFps = Math.min(fps, maxFps);
            } catch (RuntimeException ignored) { /* The pinned SDK negotiates the requested rate. */ }
            return camera.init(inputSize.width(), inputSize.height(), inputFps, rotation);
        } catch (Exception ignored) { return false; }
    }
    String currentCameraIdForRelease() {
        try { return camera.getCurrentCameraId(); } catch(RuntimeException ignored) { return null; }
    }
    int captureWidth() { if (inputSize == null) throw new IllegalStateException("No negotiated input"); return inputSize.width(); }
    int captureHeight() { if (inputSize == null) throw new IllegalStateException("No negotiated input"); return inputSize.height(); }
    float[] compositorMesh(int width,int height) {
        return PhoneCompositorGeometry.mesh(captureWidth(),captureHeight(),PhoneOutputRotation.rotation(sensorToPortrait,output),width,height);
    }
    @Override public OrientationConfig getOrientationConfig() {
        int fixed = PhoneOutputRotation.rotation(sensorToPortrait, output);
        // Explicit orientation and portrait flag; NONE + non-null fields disables SDK sensor-driven in-session rotation.
        return new OrientationConfig(fixed, output.portrait(), OrientationForced.NONE);
    }
    @Override public boolean isRunning() { return running; }
    @Override boolean readyNow() { return running && ready && permission() && actualSelectedCamera(); }

    private void lost(int g, String message) {
        ui.post(() -> {
            if (!running || epoch != g) return;
            running = ready = false;
            observer.lost(message);
        });
    }
    @Override public synchronized void start(SurfaceTexture texture) {
        if (running) return;
        int g = ++epoch;
        setSurfaceTexture(texture);
        ready = false;
        running = true;
        ui.post(() -> { if (running && epoch == g) observer.waiting("Waiting for moving " + choice.label.toLowerCase(java.util.Locale.ROOT) + " images."); });
        if (!permission() || inputSize == null) { lost(g, "Phone camera permission or supported mode unavailable."); return; }
        try {
            PreviewFrameEvidence witness = new PreviewFrameEvidence(texture.getTimestamp());
            camera.setCameraCallback(new CameraCallbacks() {
                @Override public void onCameraChanged(CameraHelper.Facing selected) {
                    if (selected != facing) lost(g, "Selected phone camera changed; reconnect source.");
                }
                @Override public void onCameraError(String ignored) { lost(g, "Phone camera could not open or stopped."); }
                @Override public void onCameraOpened() { /* A callback alone is not frame evidence. */ }
                @Override public void onCameraDisconnected() { lost(g, "Phone camera disconnected."); }
            });
            camera.start(texture);
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!running || epoch != g || ready) return;
                    if (!permission() || texture.isReleased()) { lost(g, "Phone camera permission or preview lost."); return; }
                    try {
                        if (actualSelectedCamera() && witness.observe(texture.getTimestamp())) {
                            ready = true;
                            observer.ready(choice.label + " ready: " + inputSize.width() + "x" + inputSize.height()
                                + " input (requested " + inputFps + " fps); output " + output.resolutionLabel() + ".");
                        } else ui.postDelayed(this, 150);
                    } catch (RuntimeException ignored) { lost(g, "Phone camera preview unavailable."); }
                }
            }, 150);
        } catch (RuntimeException ignored) { lost(g, "Phone camera preview could not start."); }
    }
    @Override public synchronized void stop() {
        ++epoch; running = ready = false;
        try { camera.stop(); } catch (RuntimeException ignored) {}
    }
    @Override public void release() { stop(); camera.release(); }
}
