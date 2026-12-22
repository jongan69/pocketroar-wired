package com.pocketroar.wired;

import com.serenegiant.usb.UVCParam;
import org.junit.Test;
import static org.junit.Assert.*;

public final class DirectArtifactTest {
    @Test public void buildFlagMatchesPublicApiOnExactCandidate() {
        boolean present;
        try { UVCParam.class.getMethod("setDirectPreviewOnly",boolean.class); present = true; }
        catch (NoSuchMethodException e) { present = false; }
        assertEquals(BuildConfig.DIRECT_UVC_AVAILABLE,present);
    }

    @Test public void alternativeArtifactUsesAnIsolatedDebugPackage() {
        assertEquals(BuildConfig.DIRECT_UVC_AVAILABLE, BuildConfig.APPLICATION_ID.endsWith(".perf"));
        if (BuildConfig.DIRECT_UVC_AVAILABLE) assertTrue(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
    }

    @Test public void labSourcesNeverPublishToPublicDestinations() {
        for (StreamPolicy.Mode mode : StreamPolicy.Mode.values()) {
            assertTrue(StreamPolicy.sourceAllowed(mode,false,false,true));
            assertEquals(mode == StreamPolicy.Mode.LAB,StreamPolicy.sourceAllowed(mode,true,false,true));
            assertEquals(mode == StreamPolicy.Mode.LAB,StreamPolicy.sourceAllowed(mode,false,true,true));
            assertFalse(StreamPolicy.sourceAllowed(mode,false,true,false));
            assertFalse(StreamPolicy.sourceAllowed(mode,true,false,false));
        }
    }
}
