package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

/** Future ownership contract, executable only in tests. No production dependencies. */
public final class BackgroundStreamContractTest {
    private static final int VISIBLE = 1, OPT_IN = 2, NOTIFIED = 4, USB = 8;
    private static final int CAMERA = 16, MIC = 32, DESTINATION = 64;
    private static final int CAPTURE = NOTIFIED | USB | CAMERA | MIC | DESTINATION;
    private static final int START = VISIBLE | OPT_IN | CAPTURE;

    private static final class Fixture {
        private Object token;
        private boolean active;

        Object start(int conditions) {
            if (token != null || conditions != START) return null;
            return token = new Object(); // Stands for a fresh process-local nonce, not credentials.
        }

        boolean promote(Object t, int conditions) {
            if (!current(t) || active) return false;
            if (conditions != START) {
                stop(t);
                return false;
            }
            return active = true;
        }

        boolean acceptsMedia(Object t, int conditions) {
            if (!current(t) || !active) return false;
            if ((conditions & CAPTURE) == CAPTURE) return true;
            stop(t);
            return false;
        }

        boolean stop(Object t) {
            if (!current(t)) return false;
            token = null;
            active = false;
            return true;
        }

        private boolean current(Object t) { return t != null && t == token; }
    }

    @Test public void startAndPromotionRequireAllPreconditions() {
        for (int i = 0; i < START; i++) {
            var f = new Fixture();
            assertNull(f.start(i));
            Object t = f.start(START);
            assertNotNull(t);
            assertNull(f.start(START));
            assertFalse(f.acceptsMedia(t, START));
            assertFalse(f.promote(t, i));
            assertFalse(f.promote(t, START)); // Lost race never restarts the attempt.
        }
    }

    @Test public void activeServiceCanOutliveActivityButNotLostPrerequisites() {
        for (int bit = NOTIFIED; bit <= DESTINATION; bit <<= 1) {
            var f = new Fixture();
            Object t = f.start(START);
            assertTrue(f.promote(t, START));
            assertFalse(f.promote(t, START));
            assertTrue(f.acceptsMedia(t, CAPTURE));
            assertFalse(f.acceptsMedia(t, CAPTURE ^ bit));
            assertFalse(f.acceptsMedia(t, CAPTURE));
        }
    }

    @Test public void stopInvalidatesPendingAndActiveTokensAndCannotStopSuccessor() {
        var f = new Fixture();
        Object old = f.start(START);
        assertTrue(f.stop(old));
        assertFalse(f.promote(old, START));
        Object next = f.start(START);
        assertTrue(f.promote(next, START));
        assertFalse(f.stop(old));
        assertFalse(f.acceptsMedia(old, CAPTURE));
        assertTrue(f.acceptsMedia(next, CAPTURE));
        assertTrue(f.stop(next));
        assertFalse(f.stop(next));
        assertFalse(f.acceptsMedia(next, CAPTURE));
    }

    @Test public void recreationDoesNotRestoreAuthorization() {
        var f = new Fixture();
        Object old = f.start(START);
        assertTrue(f.promote(old, START));
        var recreated = new Fixture();
        assertFalse(recreated.promote(null, START));
        assertFalse(recreated.promote(old, START));
        assertFalse(recreated.acceptsMedia(old, CAPTURE));
        assertFalse(recreated.stop(old));
        assertNotNull(recreated.start(START));
    }
}
