package com.pocketroar.wired;

import android.app.Instrumentation;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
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
            StableCameraCompositor bridge = lab.bridge;
            RtmpStream stream = lab.stream;
            lab.qualifyOriginalMarker();
            long beforeSlate = stream.getStreamClient().getSentVideoFrames();
            long beginning = SystemClock.elapsedRealtime();
            bridge.delayReplacement(9000);
            await("slate started", 1500, bridge, lab.failed, () -> bridge.presented() == StableCameraCompositor.Phase.SLATE);
            await("slate advanced beyond 7 seconds", 8500, bridge, lab.failed,
                () -> SystemClock.elapsedRealtime() - beginning >= 7800
                    && bridge.presented() == StableCameraCompositor.Phase.SLATE
                    && bridge.phaseFrames() > 140 && stream.getStreamClient().getSentVideoFrames() > beforeSlate + 100);
            assertEquals(0, bridge.cutovers());

            await("latched replacement rendered", 3500, bridge, lab.failed,
                () -> bridge.presented() == StableCameraCompositor.Phase.REPLACEMENT && bridge.phaseFrames() >= 3);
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
            StableCameraCompositor bridge = lab.bridge;
            RtmpStream stream = lab.stream;
            lab.qualifyOriginalMarker();
            bridge.showSlate();
            await("slate shown", 1500, bridge, lab.failed,
                () -> bridge.presented() == StableCameraCompositor.Phase.SLATE);
            long sent = stream.getStreamClient().getSentVideoFrames();
            bridge.warmWithoutFrames(9000);
            await("pending candidate", 2000, bridge, lab.failed, bridge::candidatePending);
            await("empty candidate disposed", 11_000, bridge, lab.failed, () -> !bridge.candidatePending()
                && "Candidate timed out without a drawable frame".equals(bridge.candidateResult()));
            assertEquals(StableCameraCompositor.Phase.SLATE, bridge.presented());
            assertEquals(0, bridge.cutovers());
            assertEquals(1, lab.connected.get());
            assertTrue(stream.getStreamClient().getSentVideoFrames() > sent + 100);
            assertSame(bridge, stream.getVideoSource());
            bridge.warmMarkerAfterRetirement();
            await("fresh input after timeout", 3500, bridge, lab.failed,
                () -> bridge.presented() == StableCameraCompositor.Phase.REPLACEMENT && bridge.phaseFrames() >= 3);
            assertEquals(1, bridge.cutovers());
            assertEquals(1, lab.connected.get());
            assertSame(bridge, stream.getVideoSource());
        }
    }

    @Test public void portraitBridgePreservesOneEncodedPublisherAcrossSlateAndReplacement() {
        assumeTrue("Explicit opt-in private portrait receiver fixture", "true".equals(InstrumentationRegistry.getArguments().getString("bridge_portrait_lab")));
        assumeTrue("Requires a debug lab build", BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        try (PrivatePublisher lab = new PrivatePublisher(StableCameraCompositor.fixture(StreamPolicy.Output.PORTRAIT),
                "rtmp://127.0.0.1:19355/live", "wired-bridge-portrait-test", StreamPolicy.Output.PORTRAIT)) {
            StableCameraCompositor bridge=lab.bridge;
            lab.qualifyOriginalMarker();
            long sent=lab.stream.getStreamClient().getSentVideoFrames();
            bridge.delayReplacement(3000);
            await("portrait slate advances",5000,bridge,lab.failed,()-> bridge.presented()==StableCameraCompositor.Phase.SLATE
                && lab.stream.getStreamClient().getSentVideoFrames()>sent+30);
            await("portrait replacement",6000,bridge,lab.failed,()-> bridge.presented()==StableCameraCompositor.Phase.REPLACEMENT && bridge.phaseFrames()>=3);
            lab.keyframe();
            long after=lab.stream.getStreamClient().getSentVideoFrames();
            await("portrait replacement sustained",3500,bridge,lab.failed,()->lab.stream.getStreamClient().getSentVideoFrames()>after+30);
            assertEquals(1,lab.connected.get()); assertEquals(1,bridge.cutovers()); assertSame(bridge,lab.stream.getVideoSource());
        }
    }

    @Test public void staticReconnectSlateContinuesRealEncodedPacketsWithoutCamera() {
        assumeTrue("Explicit opt-in private static slate receiver test",
            "true".equals(InstrumentationRegistry.getArguments().getString("bridge_static_lab")));
        assumeTrue("Requires a debug lab build", BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        AtomicInteger slateSwaps = new AtomicInteger();
        AtomicReference<String> failure = new AtomicReference<>();
        StableCameraCompositor.Observer observer = new StableCameraCompositor.Observer() {
            @Override public void cameraPresented(CameraRecovery.Identity ignored) { failure.set("Unexpected camera"); }
            @Override public void slatePresented() { slateSwaps.incrementAndGet(); }
            @Override public void failure(String reason) { failure.set(reason); }
        };
        Handler ui = new Handler(Looper.getMainLooper());
        assertThrows(IllegalArgumentException.class, () -> StableCameraCompositor.experimental(false, ui, observer));
        StableCameraCompositor bridge = StableCameraCompositor.experimental(true, ui, observer);
        try (PrivatePublisher lab = new PrivatePublisher(bridge)) {
            await("static slate presented over private RTMP", 10_000, bridge, failure,
                () -> lab.connected.get() == 1 && slateSwaps.get() == 1 && lab.stream.getStreamClient().getSentVideoFrames() > 20);
            lab.keyframe();
            long sent = lab.stream.getStreamClient().getSentVideoFrames();
            long started = SystemClock.elapsedRealtime();
            await("static slate sustained beyond former watchdog", 10_000, bridge, failure,
                () -> lab.stream.getStreamClient().getSentVideoFrames() > sent + 120
                    && SystemClock.elapsedRealtime() - started > 7500);
            assertEquals(1, lab.connected.get());
            assertEquals(1, slateSwaps.get());
            assertSame(bridge, lab.stream.getVideoSource());
            assertEquals(StableCameraCompositor.Phase.SLATE, bridge.presented());
        }
        assertFalse(bridge.isRunning());
    }

    static final class PrivatePublisher implements AutoCloseable {
        private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        final StableCameraCompositor bridge;
        final AtomicInteger connected = new AtomicInteger();
        final AtomicReference<String> failed = new AtomicReference<>();
        RtmpStream stream;

        PrivatePublisher() { this(StableCameraCompositor.fixture()); }

        PrivatePublisher(StableCameraCompositor bridge) {
            this(bridge, "rtmp://127.0.0.1:19355/live", "wired-bridge-test");
        }

        PrivatePublisher(StableCameraCompositor bridge, String server, String key) {
            this(bridge,server,key,StreamPolicy.Output.LANDSCAPE);
        }
        PrivatePublisher(StableCameraCompositor bridge, String server, String key, StreamPolicy.Output output) {
            this.bridge = bridge;
            String endpoint = StreamPolicy.endpoint(StreamPolicy.Mode.LAB, server, key,
                BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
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
                        StreamPolicy.FPS, StreamPolicy.KEYFRAME_SECONDS, output.rotation())
                    || !stream.prepareAudio(StreamPolicy.MIC_HZ, true, StreamPolicy.MIC_BITS)) {
                    failed.set("Device rejected test encoder settings");
                    return;
                }
                stream.startStream(endpoint);
            });
        }

        void qualifyOriginalMarker() {
            await("original marker sent", 10_000, bridge, failed,
                () -> connected.get() == 1 && bridge.presented() == StableCameraCompositor.Phase.ORIGINAL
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

    static void await(String state, long maxMs, StableCameraCompositor bridge,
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
