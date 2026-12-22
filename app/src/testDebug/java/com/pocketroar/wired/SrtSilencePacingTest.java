package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SrtSilencePacingTest {
    @Test public void matchesOneAacFrameInStereoPcm16() {
        assertEquals(48_000, SrtSilencePacing.SAMPLE_RATE);
        assertEquals(1_024, SrtSilencePacing.SAMPLES_PER_CHANNEL);
        assertEquals(4_096, SrtSilencePacing.PCM_BYTES);
        assertEquals(562, SrtSilencePacing.dueSlot(12_000_000_000L));
        assertEquals(2_812, SrtSilencePacing.dueSlot(60_000_000_000L));
    }

    @Test public void absoluteDeadlinesHaveNoCumulativeRounding() {
        assertEquals(21_333_334, SrtSilencePacing.deadlineNanos(1));
        assertEquals(64_000_000, SrtSilencePacing.deadlineNanos(3));
        assertEquals(60_000_000_000L, SrtSilencePacing.deadlineNanos(2_812)
                + 10_666_666L);
        for (int slot = 1; slot <= 2_812; slot++) {
            long deadline = SrtSilencePacing.deadlineNanos(slot);
            assertEquals(slot - 1L, SrtSilencePacing.dueSlot(deadline - 1));
            assertEquals(slot, SrtSilencePacing.dueSlot(deadline));
        }
    }

    @Test public void aLateWakeSkipsStaleSlotsWithoutMovingTheCadence() {
        assertEquals(0, SrtSilencePacing.dueSlot(12_000_000));
        assertEquals(1, SrtSilencePacing.dueSlot(40_000_000));
        assertEquals(4, SrtSilencePacing.dueSlot(100_000_000));
        assertEquals(106_666_667, SrtSilencePacing.deadlineNanos(5));
    }
}
