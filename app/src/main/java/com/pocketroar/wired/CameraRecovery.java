package com.pocketroar.wired;

/** Policy for an already-authorized, still-connected broadcast, not an ingest retry. */
final class CameraRecovery {
    static final long HOLD_MS = 60_000;
    static final long INITIAL_DELAY_MS = 2_000;
    static final long RETRY_MS = 10_000;

    // USB device ID can change on replug. Match the selected vendor/product
    // and require the sole UVC camera; never switch to the built-in camera.
    record Identity(int vendor, int product) {
        boolean matches(int vendor, int product) {
            return this.vendor == vendor && this.product == product;
        }
    }
    static boolean canHold(boolean enabled, boolean publishing, boolean synthetic, Identity identity) {
        return enabled && publishing && !synthetic && identity != null;
    }
    static boolean expired(long now, long deadline) { return now >= deadline; }
    private CameraRecovery() {}
}
