package com.pocketroar.wired;

/** Bounded callback order for one explicit preview. Called while holding the source lock. */
final class UsbPreviewAttempt {
    private enum Phase { SCANNING, DEVICE, CAMERA, FRAME, READY, CLOSED }
    private Phase phase = Phase.SCANNING;
    private boolean retried;

    boolean select() {
        if (phase != Phase.SCANNING) return false;
        phase = Phase.DEVICE;
        return true;
    }
    boolean deviceOpened() {
        if (phase != Phase.DEVICE) return false;
        phase = Phase.CAMERA;
        return true;
    }
    boolean cameraOpened() {
        if (phase != Phase.CAMERA) return false;
        phase = Phase.FRAME;
        return true;
    }
    boolean firstFrame() {
        if (phase != Phase.FRAME) return false;
        phase = Phase.READY;
        return true;
    }
    boolean retry(boolean openError, boolean sameAttachedCamera, boolean permitted) {
        if ((phase != Phase.FRAME && !(openError && phase == Phase.CAMERA))
            || retried || !sameAttachedCamera || !permitted) return false;
        retried = true;
        phase = Phase.SCANNING;
        return true;
    }
    boolean waitingForFrame() { return phase == Phase.FRAME; }
    boolean close() {
        if (phase == Phase.CLOSED) return false;
        phase = Phase.CLOSED;
        return true;
    }
}
