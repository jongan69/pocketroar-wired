package com.pocketroar.wired;

/** The absolute 48 kHz AAC-LC clock used by the private synthetic SRT fixtures. */
final class SrtSilencePacing {
    static final int SAMPLE_RATE = 48_000;
    static final int SAMPLES_PER_CHANNEL = 1_024;
    static final int PCM_BYTES = SAMPLES_PER_CHANNEL * 2 * Short.BYTES;
    // 1,024 / 48,000 seconds == 8 / 375 seconds.
    private static final long NUMERATOR_NS = 8_000_000_000L;
    private static final long DENOMINATOR = 375L;

    private SrtSilencePacing() {}

    /** Round up each deadline by less than 1 ns; never add a rounded period repeatedly. */
    static long deadlineNanos(long slot) {
        return (slot / DENOMINATOR) * NUMERATOR_NS
                + ((slot % DENOMINATOR) * NUMERATOR_NS + DENOMINATOR - 1) / DENOMINATOR;
    }

    /** Most recent due slot. A stalled source skips expired slots rather than bursting old PCM. */
    static long dueSlot(long elapsedNanos) {
        if (elapsedNanos <= 0) return 0;
        return (elapsedNanos / NUMERATOR_NS) * DENOMINATOR
                + ((elapsedNanos % NUMERATOR_NS) * DENOMINATOR) / NUMERATOR_NS;
    }
}
