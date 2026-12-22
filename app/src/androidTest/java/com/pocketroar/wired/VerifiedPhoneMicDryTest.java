package com.pocketroar.wired;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Safety wiring smoke: no calls to AudioSource.init/start, no microphone permission or receiver. */
public final class VerifiedPhoneMicDryTest {
    @Test public void routeAdapterCanBeConstructedOnlyForFixedPrivateFixture() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertThrows(IllegalArgumentException.class,
            () -> new VerifiedPhoneMicLabSource(context, "rtmps://example.invalid/live/fixture"));
        assertThrows(IllegalArgumentException.class,
            () -> new VerifiedPhoneMicLabSource(context, "rtmp://127.0.0.1:19355/live/other"));
        assumeTrue(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        VerifiedPhoneMicLabSource fixture =
            new VerifiedPhoneMicLabSource(context, "rtmp://127.0.0.1:19355/live/wired-bridge-test");
        assertFalse(fixture.isRunning());
        assertFalse(fixture.explicitlyEnableVerifiedPhoneMic());
        fixture.cameraLost(true);
        fixture.stop();
        fixture.release();
        assertFalse(fixture.isRunning());
    }
}
