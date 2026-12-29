package com.pocketroar.wired;

/** Bounded, visible-dock-only retry budget. Not a message delivery monitor. */
final class KickChatLoadRecovery {
    enum Failure { TRANSIENT, BLOCKED, UNAVAILABLE }
    private static final long[] DELAYS_MS = {3_000L, 10_000L};
    private int attempts;

    void reset() { attempts = 0; }

    long nextDelay(Failure failure) {
        if (failure != Failure.TRANSIENT || attempts >= DELAYS_MS.length) return 0;
        return DELAYS_MS[attempts++];
    }

    static Failure http(int status) {
        // Do not try to bypass sign-in, access restrictions or a provider rate limit.
        if (status == 401 || status == 403 || status == 429) return Failure.BLOCKED;
        return status == 408 || (status >= 500 && status <= 599)
            ? Failure.TRANSIENT : Failure.UNAVAILABLE;
    }
}
