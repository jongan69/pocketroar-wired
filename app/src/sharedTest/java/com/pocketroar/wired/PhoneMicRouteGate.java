package com.pocketroar.wired;

/** Sticky, fail-muted route policy. Callers serialize decisions and the PCM handoff. */
final class PhoneMicRouteGate {
    private boolean sessionOpen, enabled;
    private int builtInId = -1;
    private long authorization;

    void start() {
        sessionOpen = true;
        mute();
    }

    boolean explicitlyEnable(int observedBuiltInId) {
        if (!sessionOpen || observedBuiltInId < 0) return false;
        authorization++;
        builtInId = observedBuiltInId;
        enabled = true;
        return true;
    }

    void cameraLost(boolean continueOnSlate, int observedBuiltInId) {
        if (!continueOnSlate || !matches(observedBuiltInId)) mute();
    }

    long beforeRead(int observedBuiltInId) {
        if (!matches(observedBuiltInId)) {
            if (enabled) mute();
            return -1;
        }
        return authorization;
    }

    boolean afterRead(long permit, int observedBuiltInId) {
        if (permit < 0 || permit != authorization) return false;
        if (matches(observedBuiltInId)) return true;
        mute();
        return false;
    }

    void routeChanged() { mute(); }
    void mute() {
        authorization++;
        builtInId = -1;
        enabled = false;
    }

    void stop() {
        sessionOpen = false;
        mute();
    }

    private boolean matches(int observedBuiltInId) {
        return sessionOpen && enabled && observedBuiltInId >= 0 && observedBuiltInId == builtInId;
    }
}
