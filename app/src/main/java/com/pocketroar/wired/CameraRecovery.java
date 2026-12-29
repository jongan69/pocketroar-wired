package com.pocketroar.wired;

/** Local camera recovery policy. Never opens an ingest connection or starts a broadcaster. */
final class CameraRecovery {
    static final long PREVIEW_TIMEOUT_MS = 20_000;
    static final long MAX_HOLD_MS = 20 * 60_000;
    static final long ATTEMPT_MS = 12_000;
    static final long COOLDOWN_MS = 2_000;
    static final long POLL_MS = 500;

    // Identity belongs to this enumeration/attachment, not a permanently chosen camera model.
    record Identity(String deviceName, int deviceId, int vendor, int product) {}

    // The already-authorized private engineering build may opt in for real
    // cameras, including public destinations. Release remains direct UVC
    // until real-device and receiver qualification. Synthetic never opts in.
    static boolean canArm(boolean engineering, boolean synthetic, boolean optedIn) {
        return engineering && !synthetic && optedIn;
    }

    private Identity current, selectedAttempt, deniedAttachment;
    private long deadline, nextAttempt;
    private boolean closed;

    CameraRecovery(long now) { deadline = now + PREVIEW_TIMEOUT_MS; }
    boolean holding() { return !closed && current != null && deadline != 0; }
    boolean ready() { return !closed && current != null && deadline == 0; }
    // Last real, presented USB attachment is a candidate for microphone
    // attribution only. Its current physical topology must be reverified.
    Identity lastPresentedIdentity() { return closed ? null : current; }
    long holdDeadline() { return holding() ? deadline : 0; }
    boolean expired(long now) { return !closed && deadline != 0 && now >= deadline; }
    boolean canAttempt(Identity candidate, boolean pending, long now) {
        // A changed enumeration clears a previous explicit permission denial. A
        // denied attachment must not repeatedly trigger the permission prompt.
        if (deniedAttachment != null && candidate != null && !deniedAttachment.equals(candidate)) deniedAttachment = null;
        return !closed && deadline != 0 && selectedAttempt == null && !pending && candidate != null && now >= nextAttempt
            && deadline - now >= 1000 && !candidate.equals(deniedAttachment);
    }
    long beginAttempt(Identity candidate, long now) {
        if (!canAttempt(candidate, false, now)) throw new IllegalStateException("Camera attempt is not eligible");
        selectedAttempt = candidate;
        nextAttempt = now + COOLDOWN_MS;
        return Math.min(ATTEMPT_MS, deadline - now);
    }
    void retired(long now) { retired(null, false, now); }
    void retired(Identity attachment, boolean permissionDenied, long now) {
        if (!closed && (attachment == null || attachment.equals(selectedAttempt))) {
            if (permissionDenied && attachment != null) deniedAttachment = attachment;
            selectedAttempt = null;
            nextAttempt = Math.max(nextAttempt, now + COOLDOWN_MS);
        }
    }
    boolean presented(Identity camera, long now) {
        if (closed || camera == null || !camera.equals(selectedAttempt) || deadline == 0 || now >= deadline) return false;
        current = camera;
        selectedAttempt = null;
        deadline = nextAttempt = 0;
        return true;
    }
    boolean cameraLost(boolean publishing, long now) {
        if (closed || !publishing || current == null) return false;
        if (deadline == 0) {
            deadline = now + MAX_HOLD_MS;
            nextAttempt = now + COOLDOWN_MS;
        }
        return now < deadline;
    }
    void close() { closed = true; deadline = nextAttempt = 0; current = selectedAttempt = deniedAttachment = null; }
}
