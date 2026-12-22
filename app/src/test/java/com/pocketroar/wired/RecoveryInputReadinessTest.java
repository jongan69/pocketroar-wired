package com.pocketroar.wired;

import org.junit.Test;
import static com.pocketroar.wired.RecoveryInputReadiness.State.*;
import static org.junit.Assert.*;

public class RecoveryInputReadinessTest {
    @Test public void rawActivityAndDuplicateTextureAreNotCoverage() {
        var input = new RecoveryInputReadiness(9000, 1000);
        assertEquals(WARMING, input.state(50));
        assertFalse(input.latch(0, 100));
        assertFalse(input.presented(100));
        assertTrue(input.latch(22, 1000));
        assertEquals(DRAWABLE, input.state(1001));
        assertFalse(input.latch(22, 1100));
        assertTrue(input.presented(1200));
        assertEquals(LIVE, input.state(1999));
        assertEquals(STALLED, input.state(2000));
        assertFalse(input.latch(23, 2007));
    }

    @Test public void noFrameOrNoSwapBeforeDeadlineCannotCutOver() {
        var missing = new RecoveryInputReadiness(9000, 1000);
        assertEquals(TIMED_OUT, missing.state(9000));
        assertFalse(missing.latch(22, 9000));
        var unswapped = new RecoveryInputReadiness(9000, 1000);
        assertTrue(unswapped.latch(23, 8999));
        assertFalse(unswapped.presented(9000));
    }

    @Test public void drawnButUnswappedFrameKeepsSlateAndCannotEscapeTheDeadline() {
        var input = new RecoveryInputReadiness(100, 1000);
        assertFalse(input.eligibleForOutput(50));
        assertTrue(input.latch(10, 90));
        assertTrue(input.eligibleForOutput(99));
        // Selecting/drawing a candidate must not itself mark it live.
        assertEquals(DRAWABLE, input.state(99));
        assertFalse(input.eligibleForOutput(100));
        assertFalse(input.presented(100));
        var retry = new RecoveryInputReadiness(200, 1000);
        assertEquals(WARMING, retry.state(101));
        assertFalse(input.latch(11, 101));
        assertTrue(retry.latch(1, 102)); // fresh queue may restart its timestamp
        assertTrue(retry.presented(103));
        assertFalse(retry.presented(104)); // first successful swap is the only promotion
    }

    @Test public void liveFrameRenewsStallTimerButStopAlwaysWins() {
        var input = new RecoveryInputReadiness(9000, 1000);
        assertTrue(input.latch(1, 100));
        assertTrue(input.presented(101));
        assertTrue(input.latch(2, 1099));
        assertEquals(LIVE, input.state(2098));
        input.close();
        assertEquals(CLOSED, input.state(2098));
        assertFalse(input.eligibleForOutput(2098));
        assertFalse(input.latch(3, 2098));
        assertFalse(input.presented(2098));
    }
}
