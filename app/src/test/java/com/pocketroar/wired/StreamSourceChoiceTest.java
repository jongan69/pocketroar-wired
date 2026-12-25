package com.pocketroar.wired;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.pocketroar.wired.StreamSourceChoice.*;

public final class StreamSourceChoiceTest {
    @Test public void zeroUsbDefaultsBackEvenBeforePermissionAndHandlesFrontOnly() {
        assertEquals(PHONE_BACK, initial(true, true, false));
        assertEquals(PHONE_BACK, initial(true, false, false));
        assertEquals(PHONE_FRONT, initial(false, true, false));
        assertEquals(PHONE_BACK, initial(false, false, false)); // unknown/permission not granted, still choose phone
        assertEquals(USB, initial(true,true,true)); // preserve already-connected wired workflow
        assertTrue(PHONE_BACK.phone()); assertTrue(PHONE_FRONT.phone()); assertFalse(USB.phone());
    }
    @Test public void selectsRealLandscape720pWhenAvailable() {
        var full = new CaptureSize(1280,720);
        assertEquals(full,captureSize(List.of(new CaptureSize(640,360),new CaptureSize(1920,1080),full)));
    }
    @Test public void prefersLargestSmaller16x9WithoutStretchingOr4k() {
        var smaller = new CaptureSize(960,540);
        assertEquals(smaller,captureSize(List.of(new CaptureSize(3840,2160),new CaptureSize(1920,1080),
            new CaptureSize(640,360),smaller,new CaptureSize(1024,768))));
        assertEquals(new CaptureSize(1920,1080),captureSize(List.of(new CaptureSize(1920,1080))));
    }
    @Test public void rejectsUnsupportedPortraitMismatchedOrOddModes() {
        assertNull(captureSize(List.of(new CaptureSize(0,0),new CaptureSize(720,1280),new CaptureSize(640,480),
            new CaptureSize(3840,2160),new CaptureSize(176,99))));
        assertNull(captureSize(List.of()));
    }
}
