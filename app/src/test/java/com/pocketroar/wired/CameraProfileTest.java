package com.pocketroar.wired;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class CameraProfileTest {
    @Test public void preservesVerifiedSonyMode() {
        CameraProfile profile = CameraProfile.forVendor(CameraProfile.SONY_VENDOR);
        assertTrue(profile.matches(1280, 720, 30));
        assertFalse(profile.matches(1920, 1080, 30));
    }

    @Test public void experimentalUvcStartsWithOutputSized720pWithoutChangingEncodeOutput() {
        CameraProfile profile = CameraProfile.forVendor(1);
        assertTrue(profile.matches(1280, 720, 30));
        assertFalse(profile.matches(1080, 1920, 30));
        assertFalse(profile.matches(1920, 1080, 25));
        assertEquals(1280, StreamPolicy.WIDTH);
        assertEquals(720, StreamPolicy.HEIGHT);
    }
    @Test public void eachReplacementNegotiatesOnlyItsAdvertisedMode() {
        var hd = new CameraProfile.Mode(1920,1080,30);
        var output = new CameraProfile.Mode(1280,720,30);
        var sd = new CameraProfile.Mode(960,540,30);
        var sony = CameraProfile.forVendor(CameraProfile.SONY_VENDOR);
        var dji = CameraProfile.forVendor(0x1234);
        assertEquals(output,sony.recoveryMode(List.of(hd,output),null));
        assertEquals(output,dji.recoveryMode(List.of(hd,output),null));
        assertEquals(output,sony.recoveryMode(List.of(hd,output),hd));
        assertEquals(output,dji.recoveryMode(List.of(hd,output),output));
        assertEquals(output,dji.recoveryMode(List.of(output),output));
        assertEquals(sd,dji.recoveryMode(List.of(sd),null));
        assertNull(dji.recoveryMode(List.of(new CameraProfile.Mode(640,480,30)),null));
        assertNull(dji.recoveryMode(List.of(new CameraProfile.Mode(1920,1080,25)),null));
        assertEquals(output,dji.recoveryMode(List.of(),output)); // no descriptor: only exact requested readback
        assertNull(dji.recoveryMode(List.of(),hd));
        assertEquals(hd,dji.recoveryMode(List.of(hd),hd));
    }
    @Test public void oneFallbackUsesOnlyDistinctSafeAdvertisedModeAndFencesOldWitness() {
        var hd = new CameraProfile.Mode(1920,1080,30);
        var output = new CameraProfile.Mode(1280,720,30);
        var sd = new CameraProfile.Mode(960,540,30);
        var invalid = new CameraProfile.Mode(640,480,30);
        var profile = CameraProfile.forVendor(0x1234);
        var plan = profile.plan(List.of(hd,output,sd,invalid,output),hd);
        var attempt = new CameraProfile.ModeAttempt(plan);
        assertEquals(output,attempt.current());
        int previous = attempt.epoch();
        assertTrue(attempt.accepts(previous));
        assertTrue(attempt.advance());
        assertEquals(sd,attempt.current());
        assertFalse(attempt.accepts(previous));
        assertTrue(attempt.accepts(attempt.epoch()));
        assertFalse(attempt.advance());
        assertEquals(hd,profile.plan(List.of(output,hd),output).fallback());
        assertNull(profile.plan(List.of(hd),hd).fallback());
        assertNull(profile.plan(List.of(),output).fallback());
    }
}
