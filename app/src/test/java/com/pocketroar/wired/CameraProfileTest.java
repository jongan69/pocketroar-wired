package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class CameraProfileTest {
    @Test public void preservesVerifiedSonyMode() {
        CameraProfile profile = CameraProfile.forVendor(CameraProfile.SONY_VENDOR);
        assertTrue(profile.matches(1280, 720, 30));
        assertFalse(profile.matches(1920, 1080, 30));
    }

    @Test public void experimentalUvcRequestsLandscape1080pWithoutChangingEncodeOutput() {
        CameraProfile profile = CameraProfile.forVendor(1);
        assertTrue(profile.matches(1920, 1080, 30));
        assertFalse(profile.matches(1080, 1920, 30));
        assertFalse(profile.matches(1920, 1080, 25));
        assertEquals(1280, StreamPolicy.WIDTH);
        assertEquals(720, StreamPolicy.HEIGHT);
    }
}
