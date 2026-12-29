package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CameraRecoveryTest {
    private final CameraRecovery.Identity sony = new CameraRecovery.Identity("/dev/bus/usb/001/002", 2, 0x054c, 1);
    private final CameraRecovery.Identity dji = new CameraRecovery.Identity("/dev/bus/usb/001/003", 3, 0x1234, 2);

    private final CameraRecovery.Identity third = new CameraRecovery.Identity("/dev/bus/usb/001/004", 4, 0x9999, 3);
    private final CameraRecovery.Identity sonyAgain = new CameraRecovery.Identity("/dev/bus/usb/001/005", 5, 0x054c, 1);

    @Test public void requiresExplicitEngineeringRealCameraOptIn() {
        assertTrue(CameraRecovery.canArm(true,false,true));
        assertFalse(CameraRecovery.canArm(false,false,true));
        assertFalse(CameraRecovery.canArm(true,true,true));
        assertFalse(CameraRecovery.canArm(true,false,false));
    }
    @Test public void initialPreviewNeedsExactAttemptAndPresentedFrame() {
        CameraRecovery r = new CameraRecovery(100);
        assertFalse(r.ready());
        assertFalse(r.presented(sony,101));
        assertFalse(r.canAttempt(null,false,101));
        assertTrue(r.canAttempt(sony,false,101));
        assertEquals(12_000,r.beginAttempt(sony,101));
        assertFalse(r.canAttempt(dji,false,9000)); // queued/open candidate reserves the attempt
        assertFalse(r.presented(dji,102));
        assertTrue(r.presented(sony,103));
        assertTrue(r.ready());
        assertFalse(r.presented(sony,104));
        assertFalse(r.cameraLost(false,105)); // do not start or hold pre-publish
    }
    @Test public void oneExistingBroadcastSupportsThreeDistinctCameraAttachments() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0); assertTrue(r.presented(sony,100));
        assertTrue(r.cameraLost(true,1000));
        assertTrue(r.holding()); assertFalse(r.ready());
        assertFalse(r.canAttempt(dji,false,2999));
        assertTrue(r.canAttempt(dji,false,3000));
        assertEquals(12_000,r.beginAttempt(dji,3000));
        assertFalse(r.presented(sony,3001)); // old producer cannot present on B's attempt
        assertFalse(r.canAttempt(third,false,3002)); // no simultaneous candidate
        assertTrue(r.presented(dji,3100)); assertTrue(r.ready());
        assertTrue(r.cameraLost(true,4000));
        assertTrue(r.canAttempt(third,false,6000));
        r.beginAttempt(third,6000);
        assertFalse(r.presented(dji,6001));
        assertTrue(r.presented(third,6100));
        assertFalse(r.holding()); assertTrue(r.ready());
    }

    @Test public void sameVendorProductReenumerationIsNotSameAttempt() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0);
        assertFalse(r.presented(sonyAgain,100));
        r.retired(sony,false,101);
        assertFalse(r.canAttempt(sonyAgain,false,2100));
        assertTrue(r.canAttempt(sonyAgain,false,2101));
        r.beginAttempt(sonyAgain,2101);
        r.retired(sony,true,2102); // late old loss must not cancel the new attempt
        assertFalse(r.canAttempt(third,false,2200));
        assertTrue(r.presented(sonyAgain,2201));
    }

    @Test public void explicitPermissionDenialDoesNotRepromptSameAttachment() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0); assertTrue(r.presented(sony,100));
        assertTrue(r.cameraLost(true,1000));
        r.beginAttempt(dji,3000); r.retired(dji,true,3001);
        assertFalse(r.canAttempt(dji,false,8000));
        assertTrue(r.holding());
        assertTrue(r.canAttempt(third,false,8001));
        r.beginAttempt(third,8001); assertTrue(r.presented(third,8100));
    }

    @Test public void rapidRemovalBeforeFirstFrameDoesNotStopExistingBroadcast() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0); assertTrue(r.presented(sony,100));
        assertTrue(r.cameraLost(true,1000));
        r.beginAttempt(dji,3000); r.retired(dji,false,3001);
        assertFalse(r.presented(dji,3002));
        assertFalse(r.canAttempt(third,true,5001)); // old helper still retiring
        assertTrue(r.canAttempt(third,false,5001));
        r.beginAttempt(third,5001);
        r.retired(dji,false,5002); // stale callback cannot clear current selection
        assertTrue(r.presented(third,5003));
        assertTrue(r.ready());
    }

    @Test public void timeoutNeverExtendedByRepeatedLossOrAttempts() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0); assertTrue(r.presented(sony,100));
        assertTrue(r.cameraLost(true,1000));
        long end=1000+CameraRecovery.MAX_HOLD_MS;
        assertTrue(r.cameraLost(true,end-2000));
        assertEquals(1500,r.beginAttempt(sony,end-1500));
        assertTrue(r.expired(end));
        assertFalse(r.cameraLost(true,end));
        assertFalse(r.presented(sony,end));
        assertFalse(r.canAttempt(sony,false,end));
    }
    @Test public void explicitStopInvalidatesQueuedCameraAndDoesNotRestart() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0); assertTrue(r.presented(sony,100));
        assertTrue(r.cameraLost(true,1000));
        r.beginAttempt(sony,3000);
        r.close();
        r.retired(3100);
        assertFalse(r.presented(sony,3101));
        assertFalse(r.canAttempt(sony,false,4000));
        assertFalse(r.cameraLost(true,4100));
        assertFalse(r.ready());
        assertFalse(r.holding());
    }
    @Test public void previewDeadlineIsBoundedAndFailedAttemptWaitsForCleanup() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0);r.retired(12000);
        assertFalse(r.canAttempt(sony,false,13999));
        assertEquals(6000,r.beginAttempt(sony,14000));
        assertTrue(r.expired(20000));
        assertFalse(r.presented(sony,20000));
    }
}
