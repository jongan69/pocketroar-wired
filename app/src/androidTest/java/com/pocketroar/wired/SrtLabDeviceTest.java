package com.pocketroar.wired;

import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.common.AudioCodec;
import com.pedro.common.ConnectChecker;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.input.sources.audio.SilenceAudioSource;
import com.pedro.library.srt.SrtStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Opt-in one-shot caller on isolated Wi-Fi. Never accesses USB, a camera, or the microphone. */
public final class SrtLabDeviceTest {
    @Test public void publishesSyntheticAvToPrivateSrtListener() throws InterruptedException {
        var inst = InstrumentationRegistry.getInstrumentation();
        String host = InstrumentationRegistry.getArguments().getString("lab_srt_host");
        assumeNotNull(host);
        String endpoint = SrtLabEndpoint.callerUrl(host);
        var connection = new CountDownLatch(1);
        var frame = new CountDownLatch(1);
        var source = new GatedSrtPatternSource(frame::countDown);
        var failure = new AtomicReference<String>();
        var connected = new AtomicBoolean();
        var stream = new SrtStream(inst.getTargetContext(), new ConnectChecker() {
            private void failed(String event) {
                failure.compareAndSet(null, (connected.get() ? "After SRT handshake: " : "Before SRT handshake: ") + event);
                connection.countDown();
            }
            @Override public void onConnectionStarted(String ignored) {}
            @Override public void onConnectionSuccess() {
                connected.set(true);
                connection.countDown();
            }
            @Override public void onConnectionFailed(String reason) {
                failed(SrtLabEndpoint.classify(reason).name());
            }
            @Override public void onDisconnect() { failed("Disconnected"); }
            @Override public void onAuthError() { failed("Unexpected listener authentication"); }
            @Override public void onAuthSuccess() {}
            @Override public void onNewBitrate(long ignored) {}
        }, source, new SilenceAudioSource());
        try {
            stream.setVideoCodec(VideoCodec.H264);
            stream.setAudioCodec(AudioCodec.AAC);
            assertTrue("H.264 encoder preparation failed",
                    stream.prepareVideo(1280, 720, 2_000_000, 30, 2, 0));
            assertTrue("Silent AAC encoder preparation failed",
                    stream.prepareAudio(48_000, true, 96_000));
            stream.startStream(endpoint);
            assertTrue("No connection callback in 12 s", connection.await(12, TimeUnit.SECONDS));
            assertNull(failure.get(), failure.get());
            // Success precedes SrtSender.start() in 2.8.2. A written audio frame proves
            // its send loop is active before the video encoder sees its first input.
            long senderDeadline = SystemClock.uptimeMillis() + 3_000;
            while (stream.getStreamClient().getSentAudioFrames() == 0
                    && failure.get() == null && SystemClock.uptimeMillis() < senderDeadline) {
                SystemClock.sleep(20);
            }
            assertNull(failure.get(), failure.get());
            assertTrue("No silent audio written after handshake",
                    stream.getStreamClient().getSentAudioFrames() > 0);
            assertEquals("Video was sent before synthetic frames were admitted",
                    0L, stream.getStreamClient().getSentVideoFrames());
            stream.requestKeyframe();
            source.admitFrames();
            assertTrue("No synthetic frame in 5 s", frame.await(5, TimeUnit.SECONDS));
            SystemClock.sleep(12_000);
            assertTrue("Unexpected local streaming shutdown", stream.isStreaming());
            assertNull(failure.get(), failure.get());
        } finally {
            stream.release();
        }
    }
}
