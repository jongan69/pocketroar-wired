package com.pocketroar.wired;

import android.app.Instrumentation;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.common.ConnectChecker;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.input.sources.audio.SilenceAudioSource;
import com.pedro.library.rtmp.RtmpStream;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Explicitly opt-in receiver test. No platform credentials, real camera, mic, or runtime Activity. */
public final class BridgeLabDeviceTest {
    @Test public void samePublisherSendsSlateDuringNineSecondCandidateDelay() {
        assumeTrue("Run explicitly with -e bridge_lab true and private adb-reverse fixture",
            "true".equals(InstrumentationRegistry.getArguments().getString("bridge_lab")));
        assumeTrue("Requires a debug lab build", BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);

        String endpoint = StreamPolicy.endpoint(StreamPolicy.Mode.LAB, "rtmp://127.0.0.1:19355/live", "wired-bridge-test", true);
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        BridgeLabSource bridge = new BridgeLabSource();
        AtomicInteger connected = new AtomicInteger();
        AtomicReference<String> failed = new AtomicReference<>();
        RtmpStream[] publisher = new RtmpStream[1];
        try {
            inst.runOnMainSync(() -> {
                RtmpStream stream = new RtmpStream(inst.getTargetContext(), new ConnectChecker() {
                    @Override public void onConnectionStarted(String url) {}
                    @Override public void onConnectionSuccess() { connected.incrementAndGet(); }
                    @Override public void onConnectionFailed(String cause) { failed.set("Receiver connection failed"); }
                    @Override public void onDisconnect() {}
                    @Override public void onAuthError() { failed.set("Private receiver refused authorization"); }
                    @Override public void onAuthSuccess() {}
                }, bridge, new SilenceAudioSource());
                publisher[0] = stream;
                stream.setVideoCodec(VideoCodec.H264);
                stream.getStreamClient().setLogs(false);
                stream.getStreamClient().setReTries(0);
                assertTrue(stream.prepareVideo(StreamPolicy.WIDTH, StreamPolicy.HEIGHT, 2_500_000,
                    StreamPolicy.FPS, StreamPolicy.KEYFRAME_SECONDS, 0));
                assertTrue(stream.prepareAudio(StreamPolicy.MIC_HZ, true, StreamPolicy.MIC_BITS));
                stream.startStream(endpoint);
            });
            RtmpStream stream = publisher[0];
            await("original marker sent", 10_000, bridge, failed,
                () -> connected.get() == 1 && bridge.presented() == BridgeLabSource.Phase.ORIGINAL
                    && stream.getStreamClient().getSentVideoFrames() > 20);
            // The initial codec IDR may precede receiver acceptance. Make the original
            // marker independently decodable before starting the delayed transition.
            inst.runOnMainSync(stream::requestKeyframe);
            long greenStart = stream.getStreamClient().getSentVideoFrames();
            await("original keyframe and sustained marker sent", 4200, bridge, failed,
                () -> stream.getStreamClient().getSentVideoFrames() >= greenStart + 65);
            long beforeSlate = stream.getStreamClient().getSentVideoFrames();
            long beginning = SystemClock.elapsedRealtime();
            bridge.delayReplacement(9000);
            await("slate started", 1500, bridge, failed, () -> bridge.presented() == BridgeLabSource.Phase.SLATE);
            await("slate advanced beyond 7 seconds", 8500, bridge, failed,
                () -> SystemClock.elapsedRealtime() - beginning >= 7800
                    && bridge.presented() == BridgeLabSource.Phase.SLATE
                    && bridge.phaseFrames() > 140 && stream.getStreamClient().getSentVideoFrames() > beforeSlate + 100);
            assertEquals(0, bridge.cutovers());

            await("latched replacement rendered", 3500, bridge, failed,
                () -> bridge.presented() == BridgeLabSource.Phase.REPLACEMENT && bridge.phaseFrames() >= 3);
            inst.runOnMainSync(stream::requestKeyframe);
            long afterCut = stream.getStreamClient().getSentVideoFrames();
            await("replacement frames sent", 2500, bridge, failed,
                () -> stream.getStreamClient().getSentVideoFrames() > afterCut + 20);
            assertEquals(1, bridge.cutovers());
            assertEquals(1, connected.get());
            assertSame(bridge, stream.getVideoSource());
        } finally {
            inst.runOnMainSync(() -> {
                if (publisher[0] != null) publisher[0].release();
                else bridge.release();
            });
        }
        assertNull("Clean shutdown", bridge.error());
    }

    private static void await(String state, long maxMs, BridgeLabSource bridge,
                              AtomicReference<String> failure, BooleanSupplier ready) {
        long limit = SystemClock.elapsedRealtime() + maxMs;
        while (SystemClock.elapsedRealtime() < limit) {
            assertNull(failure.get());
            assertNull(bridge.error());
            if (ready.getAsBoolean()) return;
            SystemClock.sleep(25);
        }
        fail("Timed out: " + state + "; last output phase=" + bridge.presented());
    }
}
