package com.pocketroar.wired;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.OrientationForced;
import com.pedro.encoder.input.sources.video.VideoSource;
import java.util.Random;

/** Test APK only: precomputed high-motion synthetic frames, not camera footage. */
final class StressPatternSource extends VideoSource {
    private volatile boolean active;
    private HandlerThread worker;
    private Handler handler;
    private Surface surface;
    private Bitmap[] frames;
    @Override public boolean create(int w,int h,int fps,int rotation){return w==1280&&h==720&&fps==30;}
    @Override public OrientationConfig getOrientationConfig(){return new OrientationConfig(0,false,OrientationForced.LANDSCAPE);}
    @Override public boolean isRunning(){return active;}
    @Override public synchronized void start(SurfaceTexture tex){
        if(active)return;
        setSurfaceTexture(tex);tex.setDefaultBufferSize(1280,720);
        surface=new Surface(tex);final Surface output=surface;
        worker=new HandlerThread("lab-motion");worker.start();final HandlerThread thread=worker;
        handler=new Handler(worker.getLooper());final Handler loop=handler;
        active=true;
        loop.post(()->{
            Random rng=new Random(1024);
            Bitmap[] prepared=new Bitmap[16];int[] pixels=new int[320*180];
            for(int i=0;i<prepared.length;i++){
                for(int j=0;j<pixels.length;j++)pixels[j]=0xff000000|rng.nextInt(0x1000000);
                prepared[i]=Bitmap.createBitmap(pixels,320,180,Bitmap.Config.ARGB_8888);
            }
            frames=prepared;final Paint paint=new Paint(); final Rect bounds=new Rect(0,0,1280,720);
            final long start=SystemClock.uptimeMillis();
            loop.post(new Runnable(){long tick;
                public void run(){
                    if(!active||worker!=thread)return;
                    try{Canvas canvas=output.lockCanvas(null);
                        try{canvas.drawBitmap(prepared[(int)(tick%prepared.length)],null,bounds,paint);}
                        finally{output.unlockCanvasAndPost(canvas);}
                    }catch(RuntimeException ignored){}
                    long now=SystemClock.uptimeMillis();
                    tick=Math.max(tick+1,((now-start)*30)/1000+1);
                    loop.postAtTime(this,start+(tick*1000)/30);
                }
            });
        });
    }
    @Override public synchronized void stop(){
        active=false;
        Handler current=handler; HandlerThread thread=worker; Surface output=surface;
        worker=null;handler=null;surface=null;
        if(current!=null)current.post(()->{if(output!=null)output.release();if(frames!=null){for(Bitmap b:frames)b.recycle();frames=null;}thread.quitSafely();});
    }
    @Override public void release(){stop();}
}
