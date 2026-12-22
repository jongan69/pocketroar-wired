package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PhoneMicRouteGateTest {
    @Test public void explicitPermissionAndKnownBuiltInRouteAreBothRequired() {
        var gate = new PhoneMicRouteGate();
        assertFalse(gate.explicitlyEnable(12));
        gate.start();
        assertEquals(-1, gate.beforeRead(12));
        assertFalse(gate.explicitlyEnable(-1));
        assertTrue(gate.explicitlyEnable(12));
        assertTrue(gate.afterRead(gate.beforeRead(12), 12));
    }

    @Test public void alternateOrUnverifiedRouteZerosCurrentAndFuturePcm() {
        var gate = new PhoneMicRouteGate();
        gate.start();
        gate.explicitlyEnable(12);
        long read = gate.beforeRead(12);
        assertFalse(gate.afterRead(read, -1));
        assertEquals(-1, gate.beforeRead(12));
        gate.explicitlyEnable(12);
        assertEquals(-1, gate.beforeRead(13));
        assertEquals(-1, gate.beforeRead(12));
    }

    @Test public void routeCallbackInvalidatesAlreadyReadChunkEvenIfSameIdReturns() {
        var gate = new PhoneMicRouteGate();
        gate.start();
        gate.explicitlyEnable(12);
        long read = gate.beforeRead(12);
        gate.routeChanged();
        assertFalse(gate.afterRead(read, 12));
        assertEquals(-1, gate.beforeRead(12));
    }

    @Test public void cameraLossContinuesOnlyExistingVerifiedAuthorizationAndExplicitSlateOptIn() {
        var gate = new PhoneMicRouteGate();
        gate.start();
        gate.cameraLost(true, 12);
        assertEquals(-1, gate.beforeRead(12)); // cannot unmute an already muted stream
        gate.explicitlyEnable(12);
        gate.cameraLost(true, 12);
        assertTrue(gate.afterRead(gate.beforeRead(12), 12));
        gate.cameraLost(false, 12);
        assertEquals(-1, gate.beforeRead(12));
    }

    @Test public void manualMuteAndStopInvalidateOutstandingPcmAndNeverRearmOnRestart() {
        var gate = new PhoneMicRouteGate();
        gate.start();
        gate.explicitlyEnable(12);
        long read = gate.beforeRead(12);
        gate.mute();
        assertFalse(gate.afterRead(read, 12));
        gate.explicitlyEnable(12);
        read = gate.beforeRead(12);
        gate.stop();
        assertFalse(gate.afterRead(read, 12));
        gate.start();
        assertFalse(gate.afterRead(read, 12));
        assertEquals(-1, gate.beforeRead(12));
    }
}
