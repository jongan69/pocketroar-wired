package com.pocketroar.wired;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Range;
import android.util.Size;
import android.view.Surface;
import java.util.ArrayList;

/** A one-shot rear-camera candidate owned by the compositor. Camera2 closure
 * is acknowledged by the exact CameraDevice.onClosed, not a device-wide
 * availability event, SDK running flag, or timeout. The camera callback looper
 * survives compositor teardown until a pending asynchronous open has closed. */
final class NativeFallbackCameraSource extends CameraInputSource {
    private final Context context;
    private final Handler compositor;
    private final Observer observer;
    private final StreamPolicy.Output output;
    private final PhoneFallbackOpenPermit permit;
    private CameraManager manager;
    private String cameraId;
    private int rotation;
    private StreamSourceChoice.CaptureSize size;
    private Range<Integer> fpsRange;
    private HandlerThread thread;
    private Handler cameraHandler;
    private Surface input;
    private CameraDevice device;
    private CameraCaptureSession capture;
    private final ExactCameraCloseFence<CameraDevice> closeFence=new ExactCameraCloseFence<>();
    private volatile boolean running, configured, retiring, closed;
    private Runnable afterClosed;

    NativeFallbackCameraSource(Context context, Handler compositor, Observer observer,
            StreamPolicy.Output output, PhoneFallbackOpenPermit permit) {
        this.context=context; this.compositor=compositor; this.observer=observer;
        this.output=output; this.permit=permit;
    }
    private boolean authorized() {
        return permit.getAsBoolean() && context.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
    }
    @Override public boolean create(int width,int height,int fps,int requestedRotation) {
        if (!authorized() || !output.acceptsBaseSource(width,height,fps,requestedRotation)) return false;
        try {
            manager=context.getSystemService(CameraManager.class);
            if (manager==null) return false;
            for (String id:manager.getCameraIdList()) {
                CameraCharacteristics c=manager.getCameraCharacteristics(id);
                Integer facing=c.get(CameraCharacteristics.LENS_FACING), sensor=c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                if (facing==null || facing!=CameraCharacteristics.LENS_FACING_BACK || sensor==null || !PhoneOutputRotation.supported(sensor)) continue;
                StreamConfigurationMap map=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size[] candidates=map==null?null:map.getOutputSizes(SurfaceTexture.class);
                if(candidates==null) continue;
                var sizes=new ArrayList<StreamSourceChoice.CaptureSize>();
                for(Size s:candidates) sizes.add(new StreamSourceChoice.CaptureSize(s.getWidth(),s.getHeight()));
                var selected=StreamSourceChoice.captureSize(sizes);
                if(selected==null) continue;
                Range<Integer>[] rates=c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                Range<Integer> best=null;
                if(rates!=null) for(Range<Integer> r:rates) {
                    if(r.getUpper()>fps || r.getLower()<=0) continue;
                    if(best==null || r.getUpper()>best.getUpper() || (r.getUpper().equals(best.getUpper()) && r.getLower()>best.getLower())) best=r;
                }
                if(best==null) continue;
                cameraId=id; size=selected; fpsRange=best;
                rotation=PhoneOutputRotation.rotation(sensor,output);
                return true;
            }
        } catch(Exception ignored) { }
        return false;
    }
    int captureWidth(){return size.width();}
    int captureHeight(){return size.height();}
    float[] compositorMesh(int width,int height){return PhoneCompositorGeometry.mesh(captureWidth(),captureHeight(),rotation,width,height);}
    @Override public boolean isRunning(){return running;}
    @Override boolean readyNow(){return running && configured && !retiring && authorized();}
    @Override public synchronized void start(SurfaceTexture texture) {
        if (running || retiring || closed) return;
        running=true;
        setSurfaceTexture(texture);
        input=new Surface(texture);
        thread=new HandlerThread("wired-fallback-camera2");
        thread.start(); cameraHandler=new Handler(thread.getLooper());
        if(!cameraHandler.post(this::open)) { running=false; closeComplete(); lost(); }
    }
    @SuppressLint("MissingPermission") private void open() {
        if(retiring || !authorized()) { closeComplete(); lost(); return; }
        try {
            closeFence.submitted();
            manager.openCamera(cameraId,new CameraDevice.StateCallback(){
                @Override public void onOpened(CameraDevice camera) {
                    if(!closeFence.delivered(camera)){camera.close();return;}
                    device=camera;
                    if(retiring || !authorized() || !cameraId.equals(camera.getId())) { camera.close(); return; }
                    configure(camera);
                }
                @Override public void onDisconnected(CameraDevice camera){if(closeFence.delivered(camera)){device=camera;camera.close();lost();}else camera.close();}
                @Override public void onError(CameraDevice camera,int error){if(closeFence.delivered(camera)){device=camera;camera.close();lost();}else camera.close();}
                @Override public void onClosed(CameraDevice camera){
                    if(cameraId.equals(camera.getId()) && closeFence.closed(camera)) { device=null; closeComplete(); }
                }
            },cameraHandler);
        } catch(Exception ignored){if(closeFence.rejected())closeComplete();lost();}
    }
    private void configure(CameraDevice camera) {
        try {
            camera.createCaptureSession(java.util.Collections.singletonList(input),new CameraCaptureSession.StateCallback(){
                @Override public void onConfigured(CameraCaptureSession session){
                    if(retiring || device!=camera || !authorized()){session.close();camera.close();return;}
                    capture=session;
                    try {
                        CaptureRequest.Builder request=camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        request.addTarget(input);request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,fpsRange);
                        session.setRepeatingRequest(request.build(),null,cameraHandler);
                        configured=true;
                        // The compositor independently requires a NEW latched timestamp and successful EGL swap.
                        compositor.post(()->{if(readyNow())observer.ready("Rear phone camera capture configured");});
                    } catch(Exception ignored){camera.close();lost();}
                }
                @Override public void onConfigureFailed(CameraCaptureSession session){session.close();camera.close();lost();}
            },cameraHandler);
        } catch(Exception ignored){camera.close();lost();}
    }
    private void lost() {
        configured=false;
        compositor.post(()->{if(!retiring)observer.lost("Rear phone camera unavailable; reconnecting slate");});
    }
    /** The actual close acknowledgement remains pending across canceled open. */
    synchronized void retire(Runnable callback) {
        retiring=true;running=configured=false;
        if(callback!=null){
            if(afterClosed!=null)throw new IllegalStateException("Duplicate fallback retirement");
            afterClosed=callback;
        }
        if(closed || cameraHandler==null){closeComplete();return;}
        cameraHandler.post(()->{
            if(capture!=null){capture.close();capture=null;}
            if(device!=null)device.close();
            else if(closeFence.safeWithoutCallback())closeComplete();
            // Otherwise late onOpened/onError closes that same requested device.
        });
    }
    private synchronized void closeComplete() {
        if(!closed){
            closed=true; running=configured=false;
            if(input!=null){input.release();input=null;}
            if(thread!=null)thread.quitSafely();
        }
        if(afterClosed!=null){Runnable callback=afterClosed;afterClosed=null;compositor.post(callback);}
    }
    @Override public void stop(){retire(null);}
    @Override public void release(){retire(null);}
}
