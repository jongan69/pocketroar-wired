package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class UsbPreviewAttemptTest {
    @Test public void initializationCallbacksAreOrderedAndOneShot() {
        var a = new UsbPreviewAttempt();
        assertFalse(a.firstFrame());
        assertFalse(a.cameraOpened());
        assertFalse(a.deviceOpened());
        assertTrue(a.select());
        assertFalse(a.select());
        assertFalse(a.cameraOpened());
        assertTrue(a.deviceOpened());
        assertFalse(a.deviceOpened());
        assertTrue(a.cameraOpened());
        assertFalse(a.cameraOpened());
        assertTrue(a.firstFrame());
        assertFalse(a.firstFrame());
        assertFalse(a.retry(false, true, true));
    }

    @Test public void noFrameAllowsOneFreshAttemptOnlyWhileStillAttachedAndPermitted() {
        var a = opened();
        assertFalse(a.retry(false, false, true));
        assertFalse(a.retry(false, true, false));
        assertTrue(a.retry(false, true, true));
        assertFalse(a.firstFrame()); // An older helper's retained callback cannot imply readiness.
        assertTrue(a.select());
        assertTrue(a.deviceOpened());
        assertTrue(a.cameraOpened());
        assertFalse(a.retry(false, true, true));
        assertTrue(a.firstFrame());
    }

    @Test public void unplugBeforeFirstFrameOrAfterReadyIsTerminal() {
        var a = opened();
        assertTrue(a.close());
        assertFalse(a.close());
        assertFalse(a.firstFrame());
        assertFalse(a.select());
        assertFalse(a.retry(false, true, true));
        var fresh = opened();
        assertTrue(fresh.firstFrame());
        assertTrue(fresh.close());
        assertFalse(fresh.firstFrame());
    }

    @Test public void permissionWaitOrFormatNegotiationCannotRetryBlindly() {
        var a = new UsbPreviewAttempt();
        assertFalse(a.retry(false, true, true));
        assertTrue(a.select());
        assertFalse(a.retry(false, true, true));
        assertTrue(a.deviceOpened());
        assertFalse(a.retry(false, true, true));
    }

    @Test public void cameraOpenErrorGetsSameSingleRetryBudgetButNeverAtPermissionStage() {
        var a = new UsbPreviewAttempt();
        assertTrue(a.select());
        assertFalse(a.retry(true, true, true));
        assertTrue(a.deviceOpened());
        assertFalse(a.retry(true, true, false));
        assertTrue(a.retry(true, true, true));
        assertTrue(a.select());
        assertTrue(a.deviceOpened());
        assertTrue(a.cameraOpened());
        assertFalse(a.retry(false, true, true)); // One retry total across both causes.
    }

    private static UsbPreviewAttempt opened() {
        var a = new UsbPreviewAttempt();
        assertTrue(a.select());
        assertTrue(a.deviceOpened());
        assertTrue(a.cameraOpened());
        return a;
    }
}
