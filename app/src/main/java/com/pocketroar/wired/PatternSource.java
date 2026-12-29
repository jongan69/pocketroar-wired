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
    private final StreamPolicy.Output output;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private HandlerThread worker;
    private volatile boolean active;
    private Runnable cleanup;

    PatternSource(Runnable first) { this(first, StreamPolicy.Output.LANDSCAPE); }
    PatternSource(Runnable first, StreamPolicy.Output output) { this.first = first; this.output = java.util.Objects.requireNonNull(output); }
    @Override public boolean create(int w,int h,int fps,int rotation) { return output.acceptsBaseSource(w,h,fps,rotation); }
    @Override public OrientationConfig getOrientationConfig() { return output.portrait() ? new OrientationConfig(0,true,OrientationForced.NONE) : new OrientationConfig(0,false,OrientationForced.LANDSCAPE); }
    @Override public boolean isRunning() { return active; }
    @Override public synchronized void start(SurfaceTexture tex) {
        if (active) return;
        active = true;
        setSurfaceTexture(tex);
        tex.setDefaultBufferSize(output.width(),output.height());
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
                try {
                    Canvas canvas = surface.lockCanvas(null);
                    try {
                        canvas.drawColor(Color.rgb(20,30,41));
                        paint.setColor(Color.rgb(70,255,161));
                        float bar = output.width() / 8f;
                        float x = (frame * 13) % (output.width() - bar);
                        canvas.drawRect(x, output.height() * .56f, x+bar, output.height() * .71f, paint);
                        paint.setTextSize(Math.min(55f, output.width() / 22f));
                        canvas.drawText("POCKETROAR LAB · Wi-Fi test", output.width() * .05f, output.height() * .25f, paint);
                        canvas.drawText("Frame " + frame, output.width() * .05f, output.height() * .40f, paint);
                    } finally { surface.unlockCanvasAndPost(canvas); }
                    if (frame == 0) first.run();
                } catch (RuntimeException ignored) { }
                ++frame;
                handler.postAtTime(this, Math.max(SystemClock.uptimeMillis()+1, start + frame * 1000 / 30));
            }
        });
    }
    @Override public synchronized void stop() {
        active = false;
        worker = null;
        if (cleanup != null) cleanup.run();
        cleanup = null;
    }
    @Override public void release() { stop(); }
}
