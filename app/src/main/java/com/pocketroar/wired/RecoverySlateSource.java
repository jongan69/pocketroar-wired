package com.pocketroar.wired;

import android.graphics.*;
import android.os.*;
import android.view.Surface;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.OrientationForced;
import com.pedro.encoder.input.sources.video.VideoSource;

/** Clocked, opaque, local frames for an already-authorized recovery session. */
final class RecoverySlateSource extends VideoSource {
    private final Runnable firstFrame;
    private final Bitmap graphic;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private volatile boolean active;
    private volatile HandlerThread worker;
    private Runnable cleanup;

    RecoverySlateSource(Runnable firstFrame, Bitmap graphic) {
        this.firstFrame = firstFrame;
        this.graphic = graphic;
    }
    @Override public boolean create(int width,int height,int fps,int rotation) {
        return width==StreamPolicy.WIDTH && height==StreamPolicy.HEIGHT && fps==StreamPolicy.FPS;
    }
    @Override public OrientationConfig getOrientationConfig() {
        return new OrientationConfig(0,false,OrientationForced.LANDSCAPE);
    }
    @Override public boolean isRunning() { return active; }
    @Override public synchronized void start(SurfaceTexture texture) {
        if (active) return;
        active=true; setSurfaceTexture(texture);
        texture.setDefaultBufferSize(StreamPolicy.WIDTH,StreamPolicy.HEIGHT);
        final Surface surface=new Surface(texture);
        final Rect graphicBounds = new Rect(0, 0, StreamPolicy.WIDTH, StreamPolicy.HEIGHT);
        final HandlerThread thread=new HandlerThread("wired-reconnect-slate");
        worker=thread;thread.start();
        final Handler handler=new Handler(thread.getLooper());
        cleanup=() -> handler.post(() -> { surface.release(); thread.quitSafely(); });
        handler.post(new Runnable(){
            boolean first=true;
            @Override public void run() {
                if (!active || worker!=thread) return;
                try {
                    Canvas c=surface.lockCanvas(null);
                    try {
                        c.drawColor(Color.rgb(18,24,29));
                        if (graphic != null) {
                            c.drawBitmap(graphic, null, graphicBounds, null);
                        } else {
                            paint.setTypeface(Typeface.DEFAULT_BOLD);
                            paint.setColor(Color.rgb(94,242,186));paint.setTextSize(35);
                            c.drawText("POCKETROAR / WIRED",72,110,paint);
                            paint.setColor(Color.WHITE);paint.setTextSize(65);
                            c.drawText("Camera reconnecting",72,325,paint);
                            paint.setColor(Color.rgb(165,180,185));paint.setTextSize(31);
                            c.drawText("Stay tuned · microphone muted",72,390,paint);
                            paint.setColor(Color.rgb(94,242,186));
                            float x=72+(SystemClock.uptimeMillis()%1000)*.22f;
                            c.drawRoundRect(x,430,x+80,438,4,4,paint);
                        }
                    } finally { surface.unlockCanvasAndPost(c); }
                    if(first){first=false;firstFrame.run();}
                } catch(RuntimeException ignored) {
                    // The existing seven-second sent-video watchdog stops the ingest if production fails.
                }
                if (active && worker==thread) handler.postDelayed(this,Math.max(1,1000/StreamPolicy.FPS));
            }
        });
    }
    @Override public synchronized void stop() {
        active=false;worker=null;
        if(cleanup!=null)cleanup.run();
        cleanup=null;
    }
    @Override public void release(){stop();}
}
