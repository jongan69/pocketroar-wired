package com.pocketroar.wired;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.OrientationForced;
import com.pedro.encoder.input.sources.video.VideoSource;

// Debug-only producer. Not selectable outside the private-network lab mode.
final class PatternSource extends VideoSource {
    private final Runnable first;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private HandlerThread worker;
    private volatile boolean active, paused;
    private final java.util.concurrent.atomic.AtomicReference<Runnable> resumed =
        new java.util.concurrent.atomic.AtomicReference<>();
    // Instrumentation only exercises this producer in the private lab.
    void pauseFramesForTest() { paused = true; }
    void resumeFramesForTest(Runnable firstFrame) { resumed.set(firstFrame); paused = false; }
    private Runnable cleanup;

    PatternSource(Runnable first) { this.first = first; }
    @Override public boolean create(int w,int h,int fps,int rotation) { return w == 1280 && h == 720 && fps == 30; }
    @Override public OrientationConfig getOrientationConfig() { return new OrientationConfig(0,false,OrientationForced.LANDSCAPE); }
    @Override public boolean isRunning() { return active; }
    @Override public synchronized void start(SurfaceTexture tex) {
        if (active) return;
        active = true;
        paused = false;
        resumed.set(null);
        setSurfaceTexture(tex);
        tex.setDefaultBufferSize(1280,720);
        final Surface surface = new Surface(tex);
        final HandlerThread thread = new HandlerThread("wired-pattern");
        worker = thread;
        thread.start();
        final Handler handler = new Handler(thread.getLooper());
        final long start = SystemClock.uptimeMillis();
        cleanup = () -> handler.post(() -> { surface.release(); thread.quitSafely(); });
        handler.post(new Runnable() {
            long frame;
            @Override public void run() {
                if (!active || worker != thread) return;
                if (paused) {
                    ++frame;
                    handler.postAtTime(this, Math.max(SystemClock.uptimeMillis()+1, start + frame * 1000 / 30));
                    return;
                }
                try {
                    Canvas canvas = surface.lockCanvas(null);
                    try {
                        canvas.drawColor(Color.rgb(20,30,41));
                        paint.setColor(Color.rgb(70,255,161));
                        float x = (frame * 13) % 1120;
                        canvas.drawRect(x, 400, x+160, 510, paint);
                        paint.setTextSize(55);
                        canvas.drawText("POCKETROAR LAB · Wi-Fi test", 65, 180, paint);
                        canvas.drawText("Frame " + frame, 65, 285, paint);
                    } finally { surface.unlockCanvasAndPost(canvas); }
                    if (frame == 0) first.run();
                    Runnable callback = resumed.getAndSet(null);
                    if (callback != null) callback.run();
                } catch (RuntimeException ignored) { }
                ++frame;
                handler.postAtTime(this, Math.max(SystemClock.uptimeMillis()+1, start + frame * 1000 / 30));
            }
        });
    }
    @Override public synchronized void stop() {
        active = false;
        paused = false;
        resumed.set(null);
        worker = null;
        if (cleanup != null) cleanup.run();
        cleanup = null;
    }
    @Override public void release() { stop(); }
}
