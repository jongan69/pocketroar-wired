package com.pocketroar.wired;

import org.junit.Test;
import static com.pocketroar.wired.CapturePermissionGate.NONE;
import static com.pocketroar.wired.CapturePermissionGate.Result.*;
import static org.junit.Assert.*;

public final class CapturePermissionGateTest {
    @Test public void onlyForegroundSingleRequestCanProceedOnce() {
        var gate = new CapturePermissionGate();
        assertEquals(NONE, gate.begin());
        gate.entered();
        int request = gate.begin();
        assertNotEquals(NONE, request);
        assertEquals(NONE, gate.begin());
        assertEquals(IGNORE, gate.result(request - 1, true, true));
        assertTrue(gate.pending());
        assertEquals(PROCEED, gate.result(request, true, true));
        assertEquals(IGNORE, gate.result(request, true, true));
        assertFalse(gate.pending());
    }

    @Test public void leavingOrSurfaceCancellationNeverRevivesPreview() {
        var gate = new CapturePermissionGate();
        gate.entered();
        int first = gate.begin();
        gate.left();
        assertEquals(IGNORE, gate.result(first, true, true));
        gate.entered();
        int second = gate.begin();
        assertNotEquals(first, second);
        assertEquals(IGNORE, gate.result(first, true, true));
        assertTrue(gate.pending());
        gate.cancel();
        assertEquals(IGNORE, gate.result(second, true, true));
    }

    @Test public void newActivityDoesNotReuseOutstandingRequestCode() {
        var old = new CapturePermissionGate();
        old.entered();
        int oldRequest = old.begin();
        old.left();
        var fresh = new CapturePermissionGate();
        fresh.entered();
        int newRequest = fresh.begin();
        assertNotEquals(oldRequest, newRequest);
        assertEquals(IGNORE, fresh.result(oldRequest, true, true));
        assertEquals(PROCEED, fresh.result(newRequest, true, true));
    }

    @Test public void interruptedPartialOrRevokedGrantsCannotStart() {
        var gate = new CapturePermissionGate();
        gate.entered();
        assertEquals(DENIED, gate.result(gate.begin(), false, true));
        assertEquals(DENIED, gate.result(gate.begin(), true, false));
        assertFalse(gate.pending());
        assertEquals(PROCEED, gate.result(gate.begin(), true, true));
    }
}
