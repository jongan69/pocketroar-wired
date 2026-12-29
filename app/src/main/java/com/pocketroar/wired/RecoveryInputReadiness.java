package com.pocketroar.wired;

/** Single-worker policy for one input texture. No USB or publishing side effects. */
final class RecoveryInputReadiness {
    enum State { WARMING, DRAWABLE, LIVE, TIMED_OUT, STALLED, CLOSED }

    private final long warmDeadlineMs, stallMs;
    private long lastTimestampNs, lastFrameMs;
    private boolean presented, closed;

    RecoveryInputReadiness(long warmDeadlineMs, long stallMs) {
        if (stallMs <= 0) throw new IllegalArgumentException("Invalid camera stall threshold");
        this.warmDeadlineMs = warmDeadlineMs;
        this.stallMs = stallMs;
    }

    /** Ignores frame notifications that did not latch a distinct usable buffer. */
    boolean latch(long timestampNs, long nowMs) {
        State state = state(nowMs);
        if (timestampNs <= lastTimestampNs || state == State.CLOSED || state == State.TIMED_OUT
            || state == State.STALLED) return false;
        lastTimestampNs = timestampNs;
        lastFrameMs = nowMs;
        return true;
    }

    boolean eligibleForOutput(long nowMs) {
        State state = state(nowMs);
        return state == State.DRAWABLE || state == State.LIVE;
    }

    /** Call only after both GL draw and EGL swap succeeded. */
    boolean presented(long nowMs) {
        if (state(nowMs) != State.DRAWABLE) return false;
        presented = true;
        return true;
    }

    State state(long nowMs) {
        if (closed) return State.CLOSED;
        if (presented) return nowMs - lastFrameMs >= stallMs ? State.STALLED : State.LIVE;
        if (nowMs >= warmDeadlineMs) return State.TIMED_OUT;
        if (lastTimestampNs == 0) return State.WARMING;
        // A first frame waiting for candidate approval or an EGL swap can
        // already be stale. Never cut away from the reconnecting slate
        // using that old buffer, even inside the overall warmup deadline.
        return nowMs - lastFrameMs >= stallMs ? State.STALLED : State.DRAWABLE;
    }

    void close() { closed = true; }
}
