package com.pocketroar.wired;

import java.util.Arrays;

/** Thread-safe pre-encoder mute for the existing microphone in an opted-in private lab. */
final class LabRecoveryAudioGate {
    private boolean cameraVisible;
    private boolean stopped;
    private volatile boolean allowed;

    synchronized void cameraShown() {
        if (!stopped) cameraVisible = true; // A restored camera never unmutes.
    }

    synchronized void beforeSlate() {
        allowed = false;
        cameraVisible = false;
    }

    synchronized boolean canResume() { return !stopped && cameraVisible && !allowed; }

    synchronized boolean resume() {
        if (stopped || !cameraVisible) return false;
        allowed = true;
        return true;
    }

    synchronized void stop() {
        stopped = true;
        beforeSlate();
    }

    byte[] process(byte[] pcm) {
        if (!allowed) Arrays.fill(pcm, (byte) 0);
        return pcm;
    }
}
