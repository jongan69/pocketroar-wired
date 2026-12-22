package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.Spinner;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.encoder.input.sources.audio.SilenceAudioSource;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Tests real lab encoder continuity without routing a fake source through the Activity. */
public final class RecoverySlateDeviceTest {
    @Test public void slateKeepsSamePrivateStreamAliveAndCanRestoreThenStop() {
        StableCameraCompositor bridge = newFixture();
        try (var lab = publisher(bridge)) {
            lab.qualifyOriginalMarker();
            long before = lab.stream.getStreamClient().getSentVideoFrames();
            bridge.delayReplacement(3_200);
            BridgeLabDeviceTest.await("clocked slate", 1_500, bridge, lab.failed,
                () -> bridge.presented() == StableCameraCompositor.Phase.SLATE);
            BridgeLabDeviceTest.await("sent slate frames", 2_500, bridge, lab.failed,
                () -> bridge.presented() == StableCameraCompositor.Phase.SLATE
                    && lab.stream.getStreamClient().getSentVideoFrames() > before + 15);
            BridgeLabDeviceTest.await("fresh replacement texture", 7_000, bridge, lab.failed,
                () -> bridge.presented() == StableCameraCompositor.Phase.REPLACEMENT);
            lab.keyframe();
            long after = lab.stream.getStreamClient().getSentVideoFrames();
            BridgeLabDeviceTest.await("replacement frames sent", 3_500, bridge, lab.failed,
                () -> lab.stream.getStreamClient().getSentVideoFrames() > after + 20);
            assertSame(bridge, lab.stream.getVideoSource());
            assertTrue(lab.stream.getAudioSource() instanceof SilenceAudioSource);
            assertEquals(1, lab.connected.get());
            assertEquals(1, bridge.cutovers());
        }
        assertFalse(bridge.isRunning());
    }

    @Test public void slateTimeoutStopsWithoutStartingANewSession() {
        StableCameraCompositor bridge = newFixture();
        try (var lab = publisher(bridge)) {
            lab.qualifyOriginalMarker();
            long start = SystemClock.elapsedRealtime();
            long deadline = start + 4_500; // Shortened lab hold; no changes to Activity presets.
            long sent = lab.stream.getStreamClient().getSentVideoFrames();
            bridge.showSlate();
            BridgeLabDeviceTest.await("slate shown", 1_500, bridge, lab.failed,
                () -> bridge.presented() == StableCameraCompositor.Phase.SLATE);
            bridge.warmWithoutFrames(1_200);
            BridgeLabDeviceTest.await("candidate expired", 3_500, bridge, lab.failed,
                () -> "Candidate timed out without a drawable frame".equals(bridge.candidateResult()));
            BridgeLabDeviceTest.await("slate continuing until hold expiry", 5_000, bridge, lab.failed,
                () -> CameraRecovery.expired(SystemClock.elapsedRealtime(), deadline)
                    && lab.stream.getStreamClient().getSentVideoFrames() > sent + 20);
            assertEquals(StableCameraCompositor.Phase.SLATE, bridge.presented());
            assertEquals(0, bridge.cutovers());
            assertSame(bridge, lab.stream.getVideoSource());
            assertEquals(1, lab.connected.get());
        } // Lab harness stops its original publisher at the deadline; no restart.
        assertFalse(bridge.isRunning());
    }

    @Test public void activityShowsRecoveryOptInOnlyInPrivateLabAndDefaultsOff() {
        assumeTrue(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(), MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> platform(activity.getWindow().getDecorView()).setSelection(0));
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                View decor = activity.getWindow().getDecorView();
                assertFalse(optIn(decor).isShown());
                platform(decor).setSelection(2);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                CheckBox optIn = optIn(activity.getWindow().getDecorView());
                assertTrue(optIn.isShown());
                assertFalse(optIn.isChecked());
            });
        } finally {
            inst.runOnMainSync(activity::finish);
        }
    }

    private static StableCameraCompositor newFixture() {
        assumeTrue(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Requires a disposable trusted private receiver",
            args.containsKey("lab_server") && args.containsKey("lab_key"));
        return StableCameraCompositor.fixture();
    }

    private static BridgeLabDeviceTest.PrivatePublisher publisher(StableCameraCompositor bridge) {
        Bundle args = InstrumentationRegistry.getArguments();
        return new BridgeLabDeviceTest.PrivatePublisher(bridge, args.getString("lab_server"), args.getString("lab_key"));
    }

    private static Spinner platform(View v) {
        if (v instanceof Spinner s && "Kick".equals(s.getItemAtPosition(0))) return s;
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            Spinner result = platform(group.getChildAt(i));
            if (result != null) return result;
        }
        return null;
    }

    private static CheckBox optIn(View v) {
        if (v instanceof CheckBox b && b.getText().toString().startsWith("Keep stream open")) return b;
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            CheckBox result = optIn(group.getChildAt(i));
            if (result != null) return result;
        }
        return null;
    }
}
