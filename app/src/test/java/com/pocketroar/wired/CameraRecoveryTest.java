package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class CameraRecoveryTest {
    @Test public void recoveryArmsOnlyForExplicitPrivateRealCameraLab() {
        assertTrue(CameraRecovery.canArm(true,StreamPolicy.Mode.LAB,false,true));
        for (StreamPolicy.Mode m : StreamPolicy.Mode.values()) if (m != StreamPolicy.Mode.LAB)
            assertFalse(CameraRecovery.canArm(true,m,false,true));
        assertFalse(CameraRecovery.canArm(false,StreamPolicy.Mode.LAB,false,true));
        assertFalse(CameraRecovery.canArm(true,StreamPolicy.Mode.LAB,true,true));
        assertFalse(CameraRecovery.canArm(true,StreamPolicy.Mode.LAB,false,false));
    }
    @Test public void onlyActiveRealCameraBroadcastCanHold() {
        var identity = new CameraRecovery.Identity(0x054c,0x0ea6);
        assertTrue(CameraRecovery.canHold(true,true,false,identity));
        assertFalse(CameraRecovery.canHold(false,true,false,identity));
        assertFalse(CameraRecovery.canHold(true,false,false,identity));
        assertFalse(CameraRecovery.canHold(true,true,true,identity));
        assertFalse(CameraRecovery.canHold(true,true,false,null));
    }
    @Test public void intentionalSwitchMaySelectDifferentCameraButAutomaticRecoveryCannot() {
        var sony = new CameraRecovery.Identity(1,2);
        var dji = new CameraRecovery.Identity(3,4);
        assertTrue(CameraRecovery.canSelect(sony,sony,false,false));
        assertFalse(CameraRecovery.canSelect(sony,dji,false,true));
        assertTrue(CameraRecovery.canSelect(sony,dji,true,false));
        assertFalse(CameraRecovery.canSelect(sony,sony,true,false));
        assertTrue(CameraRecovery.canSelect(sony,sony,true,true));
        assertFalse(CameraRecovery.canSelect(sony,null,true,true));
    }
    @Test public void holdTimeoutIsConfigurableAndBounded() {
        assertEquals(60_000L,CameraRecovery.holdMillis(0));
        assertEquals(300_000L,CameraRecovery.holdMillis(1));
        assertEquals(1_200_000L,CameraRecovery.holdMillis(2));
        assertEquals(1_200_000L,CameraRecovery.holdMillis(CameraRecovery.DEFAULT_TIMEOUT_PRESET));
    }
    @Test public void matchesModelAndExpiresAtDeadline() {
        var identity = new CameraRecovery.Identity(0x054c,0x0ea6);
        assertTrue(identity.matches(0x054c,0x0ea6));
        assertFalse(identity.matches(0x054c,0x0ea7));
        assertFalse(identity.matches(0x1234,0x0ea6));
        assertFalse(CameraRecovery.expired(59_999,60_000));
        assertTrue(CameraRecovery.expired(60_000,60_000));
    }
    @Test public void privateSwitchRequiresOldModelAbsentAndAutomaticRecoveryKeepsIdentity() {
        var sony = new CameraRecovery.Identity(1, 2);
        var dji = new CameraRecovery.Identity(3, 4);
        assertFalse(CameraRecovery.canStagePrivateRecovery(sony, dji, true, false));
        assertFalse(CameraRecovery.canStagePrivateRecovery(sony, sony, true, false));
        assertTrue(CameraRecovery.canStagePrivateRecovery(sony, dji, true, true));
        assertTrue(CameraRecovery.canStagePrivateRecovery(sony, sony, true, true));
        assertTrue(CameraRecovery.canStagePrivateRecovery(sony, sony, false, false));
        assertFalse(CameraRecovery.canStagePrivateRecovery(sony, dji, false, true));
        assertFalse(CameraRecovery.canStagePrivateRecovery(sony, null, true, true));
    }
}
