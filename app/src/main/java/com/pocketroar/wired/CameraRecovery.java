package com.pocketroar.wired;

/** Local camera recovery policy. Never opens an ingest connection or starts a broadcaster. */
final class CameraRecovery {
    static final long PREVIEW_TIMEOUT_MS = 20_000;
    static final long MAX_HOLD_MS = 20 * 60_000;
    static final long ATTEMPT_MS = 12_000;
    static final long COOLDOWN_MS = 2_000;
    static final long POLL_MS = 500;

    record Identity(int vendor, int product) {
        boolean matches(int vendor, int product) { return this.vendor == vendor && this.product == product; }
    }

    // The already-authorized private engineering build may opt in for real
    // cameras, including public destinations. Release remains direct UVC
    // until real-device and receiver qualification. Synthetic never opts in.
    static boolean canArm(boolean engineering, boolean synthetic, boolean optedIn) {
        return engineering && !synthetic && optedIn;
    }

    private Identity original, selectedAttempt;
    private long deadline, nextAttempt;
    private boolean closed;

    CameraRecovery(long now) { deadline = now + PREVIEW_TIMEOUT_MS; }
    boolean holding() { return !closed && original != null && deadline != 0; }
    boolean ready() { return !closed && original != null && deadline == 0; }
    boolean expired(long now) { return !closed && deadline != 0 && now >= deadline; }
    boolean canAttempt(Identity candidate, boolean pending, long now) {
        return !closed && deadline != 0 && selectedAttempt == null && !pending && candidate != null && now >= nextAttempt
            && deadline - now >= 1000 && (original == null || original.equals(candidate));
    }
    long beginAttempt(Identity candidate, long now) {
        if (!canAttempt(candidate, false, now)) throw new IllegalStateException("Camera attempt is not eligible");
        selectedAttempt = candidate;
        nextAttempt = now + COOLDOWN_MS;
        return Math.min(ATTEMPT_MS, deadline - now);
    }
    void retired(long now) {
        if (!closed) {
            selectedAttempt = null;
            nextAttempt = Math.max(nextAttempt, now + COOLDOWN_MS);
        }
    }
    boolean presented(Identity camera, long now) {
        if (closed || camera == null || !camera.equals(selectedAttempt) || deadline == 0 || now >= deadline
                || (original != null && !original.equals(camera))) return false;
        original = camera;
        selectedAttempt = null;
        deadline = nextAttempt = 0;
        return true;
    }
    boolean cameraLost(boolean publishing, long now) {
        if (closed || !publishing || original == null) return false;
        if (deadline == 0) {
            deadline = now + MAX_HOLD_MS;
            nextAttempt = now + COOLDOWN_MS;
        }
        return now < deadline;
    }
    void close() { closed = true; deadline = nextAttempt = 0; original = selectedAttempt = null; }
}
