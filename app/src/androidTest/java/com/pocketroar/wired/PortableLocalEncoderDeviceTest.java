package com.pocketroar.wired;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.common.ConnectChecker;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.input.sources.audio.NoAudioSource;
import com.pedro.library.base.recording.RecordController;
import com.pedro.library.rtmp.RtmpStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Test APK only, using the same PatternSource and RootEncoder 720p30 profile as
 * private streaming. Record locally, never call startStream or use a microphone,
 * real camera, credentials, ADB reverse or a network receiver.
 */
@PortableMediaLab
public final class PortableLocalEncoderDeviceTest {
    private static final long DECODE_TIMEOUT_MS = 30_000;
    private static final int MIN_FRAMES = 30; // functional smoke, not 30 fps qualification

    @Test(timeout=75_000) public void syntheticSourceRecordsDecodableLocalH264WithoutNetwork() throws Exception {
        recordSynthetic(StreamPolicy.Output.LANDSCAPE);
    }

    @Test(timeout=75_000) public void portraitSyntheticSourceRecordsDecodableLocalH264WithoutNetwork() throws Exception {
        recordSynthetic(StreamPolicy.Output.PORTRAIT);
    }

    private void recordSynthetic(StreamPolicy.Output format) throws Exception {
        assertTrue("Run the disposable debug variant",BuildConfig.WIRED_DEBUG_MODE);
        assertEquals("rtmp://127.0.0.1:19355/live",BuildConfig.WIRED_LAB_SERVER);
        assertEquals("wired-test",BuildConfig.WIRED_LAB_KEY);
        final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        final File output=File.createTempFile("wired-portable-", ".mp4",context.getCacheDir());
        assertTrue("Remove empty placeholder",output.delete());
        final CountDownLatch firstFrame=new CountDownLatch(1),recording=new CountDownLatch(1);
        final AtomicReference<String> network=new AtomicReference<>();
        final AtomicReference<Exception> recordError=new AtomicReference<>();
        PatternSource source=new PatternSource(firstFrame::countDown, format);
        RtmpStream engine=new RtmpStream(context,new ConnectChecker(){
            private void unexpected(String event){network.compareAndSet(null,event);}
            @Override public void onConnectionStarted(String ignored){unexpected("connect");}
            @Override public void onConnectionSuccess(){unexpected("connected");}
            @Override public void onConnectionFailed(String ignored){unexpected("failed");}
            @Override public void onDisconnect(){unexpected("disconnect");}
            @Override public void onAuthError(){unexpected("auth-error");}
            @Override public void onAuthSuccess(){unexpected("auth");}
            @Override public void onNewBitrate(long ignored){}
        },source,new NoAudioSource());
        try {
            engine.setVideoCodec(VideoCodec.H264);
            assertTrue("720p30 surface H264 preparation",engine.prepareVideo(StreamPolicy.WIDTH,
                StreamPolicy.HEIGHT,StreamPolicy.bitrate(0),StreamPolicy.FPS,StreamPolicy.KEYFRAME_SECONDS,format.rotation()));
            assertTrue("No-mic audio source preparation",engine.prepareAudio(StreamPolicy.MIC_HZ,true,StreamPolicy.MIC_BITS));
            engine.startRecord(output.getAbsolutePath(),RecordController.RecordTracks.VIDEO,new RecordController.Listener(){
                @Override public void onStatusChange(RecordController.Status status){
                    if(status==RecordController.Status.RECORDING)recording.countDown();
                }
                @Override public void onError(Exception e){recordError.compareAndSet(null,e==null?new Exception("record error"):e);}
                @Override public void onNewBitrate(long ignored){}
            });
            assertTrue("Synthetic first frame",firstFrame.await(12,TimeUnit.SECONDS));
            assertTrue("Local recording starts on real encoded samples",recording.await(12,TimeUnit.SECONDS));
            assertFalse("No streaming session",engine.isStreaming());
            // Deterministic sender-pressure fixture drives the same one-way
            // request budget as the real Studio control. No fake RTMP receiver
            // or physical-camera qualification is implied by a local record.
            SystemClock.sleep(1800);
            NetworkPressureMonitor pressure = new NetworkPressureMonitor();
            pressure.observe(0,0,350_000,StreamPolicy.bitrate(0),0,0);
            assertEquals(0,pressure.lowerTarget(0,StreamPolicy.bitrate(0)));
            pressure.observe(2000,2000,350_000,StreamPolicy.bitrate(0),0,0);
            int lower=pressure.lowerTarget(2000,StreamPolicy.bitrate(0));
            assertEquals(1_800_000,lower);
            engine.setVideoBitrateOnFly(lower);
            pressure.requested(2000);
            assertTrue("Encoder continues recording after requested change",engine.isRecording());
            assertFalse("Bitrate request does not start networking",engine.isStreaming());
            SystemClock.sleep(2500);
            assertNull("No write error",recordError.get());
            engine.stopRecord();
            assertNull("No final muxer write error",recordError.get());
            assertFalse("No streaming session after Stop",engine.isStreaming());
            assertNull("No network connect/auth callback",network.get());
            assertTrue("Nonempty synthetic recording",output.isFile()&&output.length()>1024);
            int decoded=decodeVideo(output,format);
            assertTrue("Functional minimum decoded frames; not a frame-rate benchmark",decoded>=MIN_FRAMES);
            assertMotion(output);
            assertContinuityAcrossRequest(output);
            Bundle metrics=new Bundle();
            metrics.putString("wired_test_kind","local-synthetic-video-only");
            metrics.putInt("wired_decoded_frames",decoded);
            metrics.putLong("wired_recorded_bytes",output.length());
            metrics.putInt("wired_requested_video_before",StreamPolicy.bitrate(0));
            metrics.putInt("wired_requested_video_after",lower);
            metrics.putString("wired_bitrate_request_proof","local record decode after explicit request; no measured bitrate or RTMP claim");
            InstrumentationRegistry.getInstrumentation().sendStatus(0,metrics);
        } finally {
            try { if(engine.isRecording()) engine.stopRecord(); }
            finally { try { engine.release(); } finally { output.delete(); } }
        }
    }

    private static void assertContinuityAcrossRequest(File file) throws Exception {
        MediaExtractor extractor=new MediaExtractor();
        try {
            extractor.setDataSource(file.getAbsolutePath());
            extractor.selectTrack(0);
            long first=-1,last=-1,maxGap=0;
            int before=0,after=0;
            while(extractor.getSampleTrackIndex()>=0) {
                long pts=extractor.getSampleTime();
                assertTrue("Valid monotonic video timestamps",pts>=0&&(last<0||pts>last));
                if(first<0)first=pts;
                if(last>=0)maxGap=Math.max(maxGap,pts-last);
                if(pts-first<1_500_000)before++;
                if(pts-first>2_000_000)after++;
                last=pts;
                if(!extractor.advance())break;
            }
            assertTrue("Encoded samples before and after bitrate request",before>=10&&after>=10);
            assertTrue("No giant encoded timestamp discontinuity after request",maxGap<1_500_000);
        } finally { extractor.release(); }
    }

    private static int decodeVideo(File file, StreamPolicy.Output output) throws Exception {
        MediaExtractor extractor=new MediaExtractor();
        MediaCodec decoder=null;
        boolean started=false;
        try {
            extractor.setDataSource(file.getAbsolutePath());
            assertEquals("Video-only fixture: no audio or other tracks",1,extractor.getTrackCount());
            MediaFormat format=extractor.getTrackFormat(0);
            assertEquals("video/avc",format.getString(MediaFormat.KEY_MIME));
            assertEquals(output.width(),format.getInteger(MediaFormat.KEY_WIDTH));
            assertEquals(output.height(),format.getInteger(MediaFormat.KEY_HEIGHT));
            extractor.selectTrack(0);
            decoder=MediaCodec.createDecoderByType("video/avc");
            decoder.configure(format,null,null,0);
            decoder.start(); started=true;
            boolean inputEnded=false,outputEnded=false;
            int decoded=0;
            long deadline=SystemClock.elapsedRealtime()+DECODE_TIMEOUT_MS;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(!outputEnded&&SystemClock.elapsedRealtime()<deadline){
                if(!inputEnded){
                    int input=decoder.dequeueInputBuffer(10_000);
                    if(input>=0){
                        ByteBuffer buffer=decoder.getInputBuffer(input);
                        assertNotNull(buffer);buffer.clear();
                        int size=extractor.readSampleData(buffer,0);
                        if(size<0){decoder.queueInputBuffer(input,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnded=true;}
                        else{
                            long pts=extractor.getSampleTime();
                            assertTrue("Valid source timestamp",pts>=0);
                            decoder.queueInputBuffer(input,0,size,pts,0);extractor.advance();
                        }
                    }
                }
                int index=decoder.dequeueOutputBuffer(info,10_000);
                if(index>=0){
                    if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)decoded++;
                    outputEnded=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    decoder.releaseOutputBuffer(index,false);
                }
            }
            assertTrue("Local decode reaches end-of-stream",outputEnded);
            return decoded;
        } finally {
            if(decoder!=null){try{if(started)decoder.stop();}finally{decoder.release();}}
            extractor.release();
        }
    }

    private static void assertMotion(File file) throws Exception {
        MediaMetadataRetriever reader=new MediaMetadataRetriever();
        Bitmap first=null,second=null;
        try{
            reader.setDataSource(file.getAbsolutePath());
            String ms=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            assertNotNull("Duration metadata",ms);
            long durationMs=Long.parseLong(ms);
            assertTrue("Recording spans at least two seconds",durationMs>=2_000);
            first=reader.getFrameAtTime(durationMs*200L,MediaMetadataRetriever.OPTION_CLOSEST);
            second=reader.getFrameAtTime(durationMs*750L,MediaMetadataRetriever.OPTION_CLOSEST);
            assertNotNull("First local playback frame",first);assertNotNull("Later local playback frame",second);
            if(first.getConfig()==Bitmap.Config.HARDWARE){Bitmap old=first;first=old.copy(Bitmap.Config.ARGB_8888,false);old.recycle();}
            if(second.getConfig()==Bitmap.Config.HARDWARE){Bitmap old=second;second=old.copy(Bitmap.Config.ARGB_8888,false);old.recycle();}
            assertNotNull("Readable first frame",first);assertNotNull("Readable later frame",second);
            assertEquals(first.getWidth(),second.getWidth());assertEquals(first.getHeight(),second.getHeight());
            int changed=0;
            for(int y=0;y<first.getHeight();y+=16)
                for(int x=0;x<first.getWidth();x+=16){
                    int a=first.getPixel(x,y),b=second.getPixel(x,y);
                    int delta=Math.abs((a>>16&255)-(b>>16&255))+Math.abs((a>>8&255)-(b>>8&255))+Math.abs((a&255)-(b&255));
                    if(delta>90)changed++;
                }
            assertTrue("Synthetic motion/text survived encode and local playback",changed>=3);
        }finally{
            if(first!=null)first.recycle();if(second!=null)second.recycle();reader.release();
        }
    }
}
