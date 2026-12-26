package com.pocketroar.wired;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.common.ConnectChecker;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.Frame;
import com.pedro.encoder.input.audio.GetMicrophoneData;
import com.pedro.encoder.input.sources.audio.AudioSource;
import com.pedro.library.rtmp.RtmpStream;
import com.pedro.rtmp.rtmp.RtmpClient;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Test-only managed-emulator host receiver qualification. The host binds
 * ephemeral TLS listeners to loopback; 10.0.2.2 is the emulator host alias.
 * Real RTMPS media transport, no device camera/mic or real provider key.
 */
public final class RootEncoderPrivateRtmpsDeviceTest {
    @Test(timeout=90_000) public void privateTrustedTlsMediaAndCertificateRejection() throws Exception {
        assertTrue("Disposable debug instrumentation only", BuildConfig.WIRED_DEBUG_MODE);
        Bundle args = InstrumentationRegistry.getArguments();
        String key = fixture(args, "wired_tls_fixture_key");
        String metadata = fixture(args, "wired_tls_fixture_metadata");
        X509TrustManager trust = trust(args.getString("wired_tls_fixture_ca"));
        int valid = port(args, "wired_tls_valid_port");
        int mismatch = port(args, "wired_tls_wrong_port");
        int untrusted = port(args, "wired_tls_untrusted_port");
        assertTrue(valid != mismatch && valid != untrusted && mismatch != untrusted);
        requireRejection(mismatch, key + "-mismatch", trust);
        requireRejection(untrusted, key + "-untrusted", null);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CountDownLatch firstFrame = new CountDownLatch(1), accepted = new CountDownLatch(1);
        AtomicBoolean failed = new AtomicBoolean(false), stopping = new AtomicBoolean(false);
        SilentPcmSource audio = new SilentPcmSource();
        RtmpStream engine = new RtmpStream(context, new ConnectChecker() {
            @Override public void onConnectionStarted(String ignored) {}
            @Override public void onConnectionSuccess() { accepted.countDown(); }
            @Override public void onConnectionFailed(String ignored) { if(!stopping.get()) failed.set(true); }
            @Override public void onDisconnect() { if(!stopping.get()) failed.set(true); }
            @Override public void onAuthError() { failed.set(true); }
            @Override public void onAuthSuccess() {}
        }, new PatternSource(firstFrame::countDown), audio);
        try {
            engine.setVideoCodec(VideoCodec.H264);
            var client = engine.getStreamClient();
            client.setLogs(false);
            client.setReTries(0);
            client.setTlsHostVerification(true);
            client.addCertificates(trust); // generated test-only CA, never a production trust override
            client.setCustomMetadata(Collections.<String,Object>singletonMap("wired_tls_fixture", metadata));
            assertTrue("Prepare real 720p30 video encoder", engine.prepareVideo(StreamPolicy.WIDTH,
                StreamPolicy.HEIGHT, StreamPolicy.bitrate(0), StreamPolicy.FPS, StreamPolicy.KEYFRAME_SECONDS, 0));
            assertTrue("Prepare silent generated PCM; no microphone", engine.prepareAudio(StreamPolicy.MIC_HZ,true,StreamPolicy.MIC_BITS));
            engine.startStream(endpoint(valid,key));
            assertTrue("Trusted matching TLS certificate reaches private ingest", accepted.await(15,TimeUnit.SECONDS));
            engine.requestKeyframe();
            assertTrue("Synthetic source actual first frame", firstFrame.await(12,TimeUnit.SECONDS));
            SystemClock.sleep(8000);
            assertTrue("Single private session remains active", engine.isStreaming());
            assertFalse("No unexpected connection failure", failed.get());
            assertTrue("Real encoded media sent", client.getSentVideoFrames() >= 60 && client.getSentAudioFrames() >= 80);
            assertTrue("Generated PCM frames emitted", audio.frames >= 100);
            Bundle metrics = new Bundle();
            metrics.putInt("wired_tls_video_packets", (int)client.getSentVideoFrames());
            metrics.putInt("wired_tls_audio_packets", (int)client.getSentAudioFrames());
            InstrumentationRegistry.getInstrumentation().sendStatus(0,metrics);
        } finally {
            stopping.set(true);
            try { if(engine.isStreaming()) engine.stopStream(); }
            finally { engine.release(); }
        }
        assertFalse("No synthetic audio thread remains",audio.isRunning());
        assertNoFixtureInProcessLogs(key,metadata);
    }

    private static String fixture(Bundle args,String name) {
        String value=args.getString(name);
        assertTrue("Expected disposable fixture only", value!=null && value.matches("wired-fixture-[a-f0-9]{32}"));
        return value;
    }
    private static int port(Bundle args,String name) {
        int port=Integer.parseInt(args.getString(name,"0"));
        assertTrue("Expected ephemeral high port",port>1024 && port<=65535);
        return port;
    }
    private static String endpoint(int port,String key) {
        return "rtmps://10.0.2.2:"+port+"/live/"+key;
    }
    private static X509TrustManager trust(String encoded) throws Exception {
        assertNotNull("Disposable fixture public CA certificate",encoded);
        byte[] der=Base64.decode(encoded,Base64.DEFAULT);
        assertTrue(der.length>100 && der.length<4096);
        var ca=CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
        KeyStore store=KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null,null);
        store.setCertificateEntry("wired-fixture-ca",ca);
        TrustManagerFactory factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        for(var manager:factory.getTrustManagers()) if(manager instanceof X509TrustManager x) return x;
        throw new AssertionError("No X509 test CA trust manager");
    }
    private static void requireRejection(int port,String key,X509TrustManager trust) throws Exception {
        CountDownLatch failure=new CountDownLatch(1);
        AtomicBoolean connected=new AtomicBoolean(false);
        RtmpClient client=new RtmpClient(new ConnectChecker() {
            @Override public void onConnectionStarted(String ignored) {}
            @Override public void onConnectionSuccess() { connected.set(true);failure.countDown(); }
            @Override public void onConnectionFailed(String ignored) { failure.countDown(); }
            @Override public void onDisconnect() {}
            @Override public void onAuthError() { failure.countDown(); }
            @Override public void onAuthSuccess() {}
        });
        client.setLogs(false);client.setReTries(0);client.setTlsHostVerification(true);
        if(trust!=null) client.addCertificates(trust);
        try {
            client.connect(endpoint(port,key));
            assertTrue("TLS rejection reported",failure.await(12,TimeUnit.SECONDS));
            assertFalse("No RTMP ingest accepted",connected.get());
        } finally {client.disconnect();}
    }
    private static void assertNoFixtureInProcessLogs(String key,String metadata) throws Exception {
        Process proc=new ProcessBuilder("/system/bin/logcat","-d","--pid="+android.os.Process.myPid(),"-v","brief")
            .redirectErrorStream(true).start();
        int hits=0, lines=0;
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(proc.getInputStream(),StandardCharsets.UTF_8))) {
            String line;
            while((line=reader.readLine())!=null) {
                assertTrue("Bound diagnostic read",++lines<20000);
                if(line.contains(key)||line.contains(metadata))hits++;
            }
            assertTrue(proc.waitFor(3,TimeUnit.SECONDS));assertEquals(0,proc.exitValue());
        } finally {proc.destroy();}
        assertEquals("Successful media/negative TLS logs contain zero disposable stream or metadata sentinels",0,hits);
    }

    /** No AudioRecord: deterministic silent stereo PCM, one AAC-frame cadence. */
    private static final class SilentPcmSource extends AudioSource {
        private final AtomicBoolean running=new AtomicBoolean(false);
        private Thread thread;
        volatile int frames;
        @Override protected boolean create(int rate,boolean stereo,boolean echo,boolean noise) {
            return rate==48000 && stereo;
        }
        @Override public synchronized void start(GetMicrophoneData consumer) {
            if(!running.compareAndSet(false,true))return;
            thread=new Thread(()->{
                byte[] pcm=new byte[1024*2*2];
                long clock=SystemClock.elapsedRealtimeNanos();
                long frame=0;
                while(running.get()){
                    long due=clock+frame*1024L*1_000_000_000L/48000L;
                    long wait=due-SystemClock.elapsedRealtimeNanos();
                    if(wait>0)LockSupport.parkNanos(wait);
                    if(!running.get())break;
                    consumer.inputPCMData(new Frame(pcm,0,pcm.length,due/1000));
                    frames++;frame++;
                }
            },"wired-silent-pcm-fixture");
            thread.setDaemon(true);thread.start();
        }
        @Override public synchronized void stop(){
            running.set(false);
            Thread old=thread;thread=null;
            if(old!=null){old.interrupt();try{old.join(1000);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
        }
        @Override public boolean isRunning(){return running.get();}
        @Override public void release(){stop();}
    }
}
