package com.pocketroar.wired;

/** Session owner publishes visible-start typed authority to the compositor thread.
 * Consent is immutable for this session, foreground type can only be marked after
 * successful visible startForeground; close is terminal. Camera2 independently
 * checks Android CAMERA permission at open and on subsequent readiness checks. */
final class PhoneFallbackOpenPermit implements java.util.function.BooleanSupplier {
    private final boolean consent;
    private volatile boolean visible, cameraType, closed;
    PhoneFallbackOpenPermit(boolean consent) { this.consent=consent; }
    void visible(boolean visible) { this.visible=visible; }
    void foregroundCameraType(boolean actuallyStarted) { cameraType=actuallyStarted && visible && !closed; }
    void close() { closed=true; visible=false; cameraType=false; }
    @Override public boolean getAsBoolean() { return consent && !closed && cameraType; }
}
