package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class CameraRecoveryTest {
    @Test public void onlyActiveRealCameraBroadcastCanHold() {
        var identity = new CameraRecovery.Identity(0x054c,0x0ea6);
        assertTrue(CameraRecovery.canHold(true,true,false,identity));
        assertFalse(CameraRecovery.canHold(false,true,false,identity));
        assertFalse(CameraRecovery.canHold(true,false,false,identity));
        assertFalse(CameraRecovery.canHold(true,true,true,identity));
        assertFalse(CameraRecovery.canHold(true,true,false,null));
    }
    @Test public void matchesModelAndExpiresAtDeadline() {
        var identity = new CameraRecovery.Identity(0x054c,0x0ea6);
        assertTrue(identity.matches(0x054c,0x0ea6));
        assertFalse(identity.matches(0x054c,0x0ea7));
        assertFalse(identity.matches(0x1234,0x0ea6));
        assertFalse(CameraRecovery.expired(59_999,60_000));
        assertTrue(CameraRecovery.expired(60_000,60_000));
    }
}
