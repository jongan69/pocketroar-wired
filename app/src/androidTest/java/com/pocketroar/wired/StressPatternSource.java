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
    private final boolean movingScene;
    private volatile boolean active;
    private volatile long presentedFrames;
    long presentedFrames() {return presentedFrames;}
    StressPatternSource(){this(false);}
    StressPatternSource(boolean movingScene){this.movingScene=movingScene;}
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
        presentedFrames=0;
        loop.post(()->{
            Random rng=new Random(1024);
            Bitmap[] prepared;
            if(movingScene){
                // One spatially coherent textured scene, translated at steady speed; unlike the
                // entropy stress generator, neighboring frames retain predictable detail.
                int w=960,h=540;int[] pixels=new int[w*h];
                for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                    int noise=rng.nextInt(50)-25;
                    int tile=((x/32)+(y/25))%4;
                    int red=clamp(60+tile*25+noise+(x*60/w));
                    int green=clamp(85+tile*22+noise+(y*50/h));
                    int blue=clamp(105+tile*18+noise);
                    pixels[y*w+x]=0xff000000|(red<<16)|(green<<8)|blue;
                }
                prepared=new Bitmap[]{Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)};
            }else{
                prepared=new Bitmap[16];int[] pixels=new int[320*180];
                for(int i=0;i<prepared.length;i++){
                    for(int j=0;j<pixels.length;j++)pixels[j]=0xff000000|rng.nextInt(0x1000000);
                    prepared[i]=Bitmap.createBitmap(pixels,320,180,Bitmap.Config.ARGB_8888);
                }
            }
            frames=prepared;final Paint paint=new Paint(movingScene?Paint.FILTER_BITMAP_FLAG:0); final Rect bounds=new Rect(0,0,1280,720);
            final Rect crop=new Rect();
            final long start=SystemClock.uptimeMillis();
            loop.post(new Runnable(){long tick;
                public void run(){
                    if(!active||worker!=thread)return;
                    try{Canvas canvas=output.lockCanvas(null);
                        try{
                            if(movingScene){
                                int x=triangle(tick*4,320),y=triangle(tick*2,180);
                                crop.set(x,y,x+640,y+360);
                                canvas.drawBitmap(prepared[0],crop,bounds,paint);
                                // Moving objects and occasional direction changes imitate a pan with foreground motion.
                                paint.setColor(0xfff7b84a);float px=triangle(tick*9,1080);
                                canvas.drawRect(px,210,px+150,400,paint);
                                paint.setColor(0xff195c90);float py=triangle(tick*3,450);
                                canvas.drawCircle(960,py+80,70,paint);
                            }else canvas.drawBitmap(prepared[(int)(tick%prepared.length)],null,bounds,paint);
                        }
                        finally{output.unlockCanvasAndPost(canvas);}
                        if(active&&worker==thread)presentedFrames++;
                    }catch(RuntimeException ignored){}
                    long now=SystemClock.uptimeMillis();
                    tick=Math.max(tick+1,((now-start)*30)/1000+1);
                    loop.postAtTime(this,start+(tick*1000)/30);
                }
            });
        });
    }
    private static int clamp(int x){return Math.max(0,Math.min(255,x));}
    private static int triangle(long t,int limit){long n=t%(2L*limit);return (int)(n<=limit?n:2L*limit-n);}
    @Override public synchronized void stop(){
        active=false;
        Handler current=handler; HandlerThread thread=worker; Surface output=surface;
        worker=null;handler=null;surface=null;
        if(current!=null)current.post(()->{if(output!=null)output.release();if(frames!=null){for(Bitmap b:frames)b.recycle();frames=null;}thread.quitSafely();});
    }
    @Override public void release(){stop();}
}
