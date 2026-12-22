package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Context;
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

        try (PrivatePublisher lab = new PrivatePublisher()) {
            BridgeLabSource bridge = lab.bridge;
            RtmpStream stream = lab.stream;
            lab.qualifyOriginalMarker();
            long beforeSlate = stream.getStreamClient().getSentVideoFrames();
            long beginning = SystemClock.elapsedRealtime();
            bridge.delayReplacement(9000);
            await("slate started", 1500, bridge, lab.failed, () -> bridge.presented() == BridgeLabSource.Phase.SLATE);
            await("slate advanced beyond 7 seconds", 8500, bridge, lab.failed,
                () -> SystemClock.elapsedRealtime() - beginning >= 7800
                    && bridge.presented() == BridgeLabSource.Phase.SLATE
                    && bridge.phaseFrames() > 140 && stream.getStreamClient().getSentVideoFrames() > beforeSlate + 100);
            assertEquals(0, bridge.cutovers());

            await("latched replacement rendered", 3500, bridge, lab.failed,
                () -> bridge.presented() == BridgeLabSource.Phase.REPLACEMENT && bridge.phaseFrames() >= 3);
            lab.keyframe();
            long afterCut = stream.getStreamClient().getSentVideoFrames();
            await("replacement frames sent", 2500, bridge, lab.failed,
                () -> stream.getStreamClient().getSentVideoFrames() > afterCut + 20);
            assertEquals(1, bridge.cutovers());
            assertEquals(1, lab.connected.get());
            assertSame(bridge, stream.getVideoSource());
        }
    }

    @Test public void emptyCandidateTimesOutWithoutInterruptingSlate() {
        assumeTrue("Explicitly opt into timeout receiver test with -e bridge_timeout_lab true",
            "true".equals(InstrumentationRegistry.getArguments().getString("bridge_timeout_lab")));
        assumeTrue("Requires a debug lab build", BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        try (PrivatePublisher lab = new PrivatePublisher()) {
            BridgeLabSource bridge = lab.bridge;
            RtmpStream stream = lab.stream;
            lab.qualifyOriginalMarker();
            bridge.showSlate();
            await("slate shown", 1500, bridge, lab.failed,
                () -> bridge.presented() == BridgeLabSource.Phase.SLATE);
            long sent = stream.getStreamClient().getSentVideoFrames();
            bridge.warmWithoutFrames(9000);
            await("pending candidate", 2000, bridge, lab.failed, bridge::candidatePending);
            await("empty candidate disposed", 11_000, bridge, lab.failed, () -> !bridge.candidatePending()
                && "Candidate timed out without a drawable frame".equals(bridge.candidateResult()));
            assertEquals(BridgeLabSource.Phase.SLATE, bridge.presented());
            assertEquals(0, bridge.cutovers());
            assertEquals(1, lab.connected.get());
            assertTrue(stream.getStreamClient().getSentVideoFrames() > sent + 100);
            assertSame(bridge, stream.getVideoSource());
        }
    }

    @Test public void usbPrewarmAndExplicitSwapStayOnOnePrivatePublisher() {
        assumeTrue("Run explicitly with -e bridge_uvc_lab true after UVC permission is granted",
            "true".equals(InstrumentationRegistry.getArguments().getString("bridge_uvc_lab")));
        assumeTrue("Requires a debug lab build", BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        try (PrivatePublisher lab = new PrivatePublisher()) {
            BridgeLabSource bridge = lab.bridge;
            RtmpStream stream = lab.stream;
            Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
            CameraRecovery.Identity first = UsbCameraSource.soleCamera(app);
            assertNotNull("Connect one already-authorized USB camera", first);
            lab.qualifyOriginalMarker();
            bridge.showSlate();
            await("slate shown", 1500, bridge, lab.failed,
                () -> bridge.presented() == BridgeLabSource.Phase.SLATE);
            bridge.warmUsb(app, first, 9000);
            await("first camera texture", 12_000, bridge, lab.failed, () -> bridge.cutovers() == 1);
            lab.keyframe();

            // Operator disconnects the first camera after this marker is visible at the receiver.
            await("camera detached or stopped delivering frames", 30_000, bridge, lab.failed,
                () -> bridge.presented() == BridgeLabSource.Phase.SLATE && UsbCameraSource.soleCamera(app) == null);
            long slateStart = stream.getStreamClient().getSentVideoFrames();
            await("wait for one camera on the slate", 30_000, bridge, lab.failed,
                () -> UsbCameraSource.soleCamera(app) != null
                    && stream.getStreamClient().getSentVideoFrames() > slateStart + 20);
            CameraRecovery.Identity next = UsbCameraSource.soleCamera(app);
            assertNotNull("Replacement disappeared before attempt", next);
            bridge.warmUsb(app, next, 9000);
            await("fresh replacement texture", 12_000, bridge, lab.failed, () -> bridge.cutovers() == 2);
            lab.keyframe();
            long afterCut = stream.getStreamClient().getSentVideoFrames();
            await("replacement frames sent", 3000, bridge, lab.failed,
                () -> stream.getStreamClient().getSentVideoFrames() > afterCut + 20);
            assertEquals(1, lab.connected.get());
            assertSame(bridge, stream.getVideoSource());
        }
    }

    private static final class PrivatePublisher implements AutoCloseable {
        private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        final BridgeLabSource bridge = new BridgeLabSource();
        final AtomicInteger connected = new AtomicInteger();
        final AtomicReference<String> failed = new AtomicReference<>();
        RtmpStream stream;

        PrivatePublisher() {
            String endpoint = StreamPolicy.endpoint(StreamPolicy.Mode.LAB,
                "rtmp://127.0.0.1:19355/live", "wired-bridge-test", true);
            inst.runOnMainSync(() -> {
                stream = new RtmpStream(inst.getTargetContext(), new ConnectChecker() {
                    @Override public void onConnectionStarted(String url) {}
                    @Override public void onConnectionSuccess() { connected.incrementAndGet(); }
                    @Override public void onConnectionFailed(String cause) { failed.set("Receiver connection failed"); }
                    @Override public void onDisconnect() {}
                    @Override public void onAuthError() { failed.set("Private receiver refused authorization"); }
                    @Override public void onAuthSuccess() {}
                }, bridge, new SilenceAudioSource());
                stream.setVideoCodec(VideoCodec.H264);
                stream.getStreamClient().setLogs(false);
                stream.getStreamClient().setReTries(0);
                if (!stream.prepareVideo(StreamPolicy.WIDTH, StreamPolicy.HEIGHT, 2_500_000,
                        StreamPolicy.FPS, StreamPolicy.KEYFRAME_SECONDS, 0)
                    || !stream.prepareAudio(StreamPolicy.MIC_HZ, true, StreamPolicy.MIC_BITS)) {
                    failed.set("Device rejected test encoder settings");
                    return;
                }
                stream.startStream(endpoint);
            });
        }

        void qualifyOriginalMarker() {
            await("original marker sent", 10_000, bridge, failed,
                () -> connected.get() == 1 && bridge.presented() == BridgeLabSource.Phase.ORIGINAL
                    && stream.getStreamClient().getSentVideoFrames() > 20);
            // Preserve bbf3c2e: initial codec IDR may precede receiver acceptance.
            keyframe();
            long greenStart = stream.getStreamClient().getSentVideoFrames();
            await("original keyframe and sustained marker sent", 4200, bridge, failed,
                () -> stream.getStreamClient().getSentVideoFrames() >= greenStart + 65);
        }

        void keyframe() { inst.runOnMainSync(stream::requestKeyframe); }

        @Override public void close() {
            inst.runOnMainSync(() -> {
                if (stream != null) stream.release();
                else bridge.release();
            });
            assertNull("Clean shutdown", bridge.error());
        }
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
