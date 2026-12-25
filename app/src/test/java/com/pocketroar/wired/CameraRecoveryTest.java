package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CameraRecoveryTest {
    private final CameraRecovery.Identity sony = new CameraRecovery.Identity(0x054c, 1);
    private final CameraRecovery.Identity dji = new CameraRecovery.Identity(0x1234, 2);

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
    @Test public void oneExistingBroadcastHoldsUntilSameModelRestored() {
        CameraRecovery r = new CameraRecovery(0);
        r.beginAttempt(sony,0); assertTrue(r.presented(sony,100));
        assertTrue(r.cameraLost(true,1000));
        assertTrue(r.holding());
        assertFalse(r.ready());
        assertFalse(r.canAttempt(sony,false,2999));
        assertFalse(r.canAttempt(dji,false,3000));
        assertTrue(r.canAttempt(sony,false,3000));
        assertEquals(12_000,r.beginAttempt(sony,3000));
        assertFalse(r.canAttempt(sony,false,15000));
        r.retired(15000);
        assertFalse(r.canAttempt(sony,false,16999));
        assertTrue(r.canAttempt(sony,false,17000));
        r.beginAttempt(sony,17000);
        assertFalse(r.presented(dji,17100));
        assertTrue(r.presented(sony,17101));
        assertFalse(r.holding());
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
