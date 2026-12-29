package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.pocketroar.wired.UsbPreviewLifecycle.Decision.*;
import static com.pocketroar.wired.UsbPreviewLifecycle.Stage.*;

public final class UsbPreviewLifecycleTest {
    private static final UsbPreviewLifecycle.Attachment SONY =
        new UsbPreviewLifecycle.Attachment("/dev/bus/usb/001/003", 1003, 0x054c, 0x0e0a);
    private static final UsbPreviewLifecycle.Attachment OTHER =
        new UsbPreviewLifecycle.Attachment("/dev/bus/usb/001/004", 1004, 0x054c, 0x0e0a);
    private static final UsbPreviewLifecycle.Attachment REUSED_ID =
        new UsbPreviewLifecycle.Attachment("/dev/bus/usb/001/003", 1003, 0x054c, 0x9999);

    private static UsbPreviewLifecycle selected() {
        UsbPreviewLifecycle gate = new UsbPreviewLifecycle();
        assertTrue(gate.select(SONY, SONY));
        return gate;
    }
    private static UsbPreviewLifecycle waiting() {
        UsbPreviewLifecycle gate = selected();
        assertEquals(ADVANCE, gate.deviceOpen(SONY, SONY, true));
        assertEquals(ADVANCE, gate.cameraOpen(SONY, SONY, true));
        return gate;
    }

    @Test public void oneStrictSequenceAndDuplicateCallbacksCannotAdvanceTwice() {
        UsbPreviewLifecycle gate = selected();
        assertFalse(gate.select(SONY, SONY));
        assertEquals(IGNORE, gate.cameraOpen(SONY, SONY, true));
        assertEquals(IGNORE, gate.firstFrame(SONY, SONY, true));
        assertEquals(ADVANCE, gate.deviceOpen(SONY, SONY, true));
        assertEquals(IGNORE, gate.deviceOpen(SONY, SONY, true));
        assertEquals(ADVANCE, gate.cameraOpen(SONY, SONY, true));
        assertEquals(IGNORE, gate.cameraOpen(SONY, SONY, true));
        assertEquals(ADVANCE, gate.firstFrame(SONY, SONY, true));
        assertEquals(READY, gate.stage());
        assertEquals(IGNORE, gate.firstFrame(SONY, SONY, true));
    }

    @Test public void detachedOrAmbiguousInventoryCannotSelect() {
        UsbPreviewLifecycle gate = new UsbPreviewLifecycle();
        assertFalse(gate.select(SONY, null));
        assertFalse(gate.select(SONY, OTHER));
        assertFalse(gate.select(SONY, REUSED_ID));
        assertEquals(SCANNING, gate.stage());
    }

    @Test public void permissionAndIdentityMustRemainValidAtEveryStage() {
        UsbPreviewLifecycle gate = selected();
        assertEquals(ABORT, gate.deviceOpen(SONY, SONY, false));
        assertEquals(CLOSED, gate.stage());
        assertEquals(IGNORE, gate.deviceOpen(SONY, SONY, true));

        gate = selected();
        assertEquals(ADVANCE, gate.deviceOpen(SONY, SONY, true));
        assertEquals(ABORT, gate.cameraOpen(SONY, REUSED_ID, true));
        assertEquals(CLOSED, gate.stage());

        gate = waiting();
        assertEquals(ABORT, gate.firstFrame(SONY, SONY, false));
        assertEquals(CLOSED, gate.stage());
        gate = waiting();
        assertEquals(ABORT, gate.firstFrame(SONY, null, true));
        assertEquals(CLOSED, gate.stage());
    }

    @Test public void unrelatedEventsCannotMutateOrAbortTheSelectedAttachment() {
        UsbPreviewLifecycle gate = waiting();
        assertEquals(IGNORE, gate.firstFrame(OTHER, SONY, true));
        assertFalse(gate.fail(OTHER));
        assertFalse(gate.fail(REUSED_ID));
        assertEquals(WAITING_FRAME, gate.stage());
        assertEquals(ADVANCE, gate.firstFrame(SONY, SONY, true));
    }

    @Test public void lossBeforeQueuedFrameAndDuplicateTerminalEventsCannotRevive() {
        UsbPreviewLifecycle gate = waiting();
        assertTrue(gate.fail(SONY));
        assertFalse(gate.fail(SONY));
        assertFalse(gate.close());
        assertEquals(IGNORE, gate.firstFrame(SONY, SONY, true));
        assertEquals(CLOSED, gate.stage());
    }

    @Test public void stopInvalidatesOldAttemptEvenWhenReplacementHasIdenticalAttachment() {
        UsbPreviewLifecycle old = waiting();
        assertTrue(old.close());
        UsbPreviewLifecycle replacement = waiting();
        assertEquals(IGNORE, old.firstFrame(SONY, SONY, true));
        assertEquals(ADVANCE, replacement.firstFrame(SONY, SONY, true));
        assertTrue(replacement.fail(SONY));
        assertEquals(CLOSED, replacement.stage());
    }
    @Test public void readyCutoverRechecksSoleDeviceAndPermission() {
        UsbPreviewLifecycle gate = waiting();
        assertFalse(gate.stillReady(SONY, true));
        assertEquals(ADVANCE, gate.firstFrame(SONY, SONY, true));
        assertTrue(gate.stillReady(SONY, true));
        assertFalse(gate.stillReady(SONY, false));
        assertFalse(gate.stillReady(OTHER, true));
        assertFalse(gate.stillReady(null, true));
        gate.close();
        assertFalse(gate.stillReady(SONY, true));
    }
}
