package com.pocketroar.wired;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic USB topology and microphone preferences. No Android devices or publisher. */
public final class BackgroundUsbRecoveryTest {
    private final CameraRecovery.Identity first = new CameraRecovery.Identity("usb/01", 1, 77, 8);
    private final CameraRecovery.Identity replacement = new CameraRecovery.Identity("usb/02", 2, 77, 8);
    private final RecoveryMicrophoneRoute.Input phone =
        new RecoveryMicrophoneRoute.Input(10, RecoveryMicrophoneRoute.Kind.PHONE);
    private final RecoveryMicrophoneRoute.Input usb =
        new RecoveryMicrophoneRoute.Input(20, RecoveryMicrophoneRoute.Kind.USB);
    private final CameraRecovery recovery = new CameraRecovery(0);
    private final RecoveryMicrophoneRoute route = new RecoveryMicrophoneRoute();

    private RecoveryMicrophoneRoute.CameraAttachment attached(CameraRecovery.Identity device) {
        var devices = List.of(new UsbCaptureTopology.Device(device, true, true));
        return RecoveryMicrophoneRoute.attachedCamera(recovery, id -> UsbCaptureTopology.presented(devices, id));
    }

    private void refresh(CameraRecovery.Identity device, long now, RecoveryMicrophoneRoute.Input expected) {
        var target = route.next(List.of(phone, usb), attached(device), now, true);
        assertEquals(expected, target);
        route.applied(target, true, now);
    }

    @Before public void loseVideoWithMicrophoneStillAttached() {
        recovery.beginAttempt(first, 0);
        assertTrue(recovery.presented(first, 100));
        refresh(first, 100, usb);
        assertTrue(recovery.cameraLost(true, 200));
        refresh(first, 200, usb); // A forced slate refresh must preserve this exact camera's input.
    }

    @Test public void sameModelReplacementWaitsForResumeAndFreshAudioEvidence() {
        assertTrue(recovery.holding());
        assertTrue(recovery.canAttempt(replacement, false, 2200));
        assertFalse(BackgroundRecoveryPolicy.canStage(false, false));
        assertNull(attached(replacement));
        refresh(replacement, 2200, phone); // Old Android input is still listed.
        assertFalse(recovery.presented(replacement, 2300));
        assertEquals(200 + CameraRecovery.MAX_HOLD_MS, recovery.holdDeadline());

        assertTrue(BackgroundRecoveryPolicy.canStage(true, false));
        recovery.beginAttempt(replacement, 3000);
        assertNull(attached(replacement));
        assertFalse(recovery.presented(first, 3050));
        assertTrue(recovery.presented(replacement, 3100));
        refresh(replacement, 3100, phone); // New video cannot certify the previous audio port.
        route.removedUsbInput(usb.id());
        refresh(replacement, 3200, usb); // The same numeric audio ID can now be reused.
    }

    @Test public void stopDuringGrantedBackgroundRetryInvalidatesVideoAndMicIdentity() {
        assertTrue(BackgroundRecoveryPolicy.canStage(false, true));
        recovery.beginAttempt(first, 2200);
        recovery.close();
        assertFalse(recovery.presented(first, 2300));
        assertNull(attached(first));
        assertFalse(recovery.canAttempt(replacement, false, 5000));
    }
}
