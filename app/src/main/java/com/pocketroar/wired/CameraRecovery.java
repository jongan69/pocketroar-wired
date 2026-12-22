package com.pocketroar.wired;

/** Policy for an already-authorized, still-connected broadcast, not an ingest retry. */
final class CameraRecovery {
    static final int DEFAULT_TIMEOUT_PRESET = 2;
    static long holdMillis(int preset) {
        return switch (preset) {
            case 0 -> 60_000L;
            case 1 -> 5 * 60_000L;
            case 2 -> 20 * 60_000L;
            default -> throw new IllegalArgumentException("Unknown recovery timeout");
        };
    }
    static final long INITIAL_DELAY_MS = 2_000;
    static final long RETRY_MS = 10_000;

    // USB device ID can change on replug. Match the selected vendor/product
    // and require the sole UVC camera; never switch to the built-in camera.
    record Identity(int vendor, int product) {
        boolean matches(int vendor, int product) {
            return this.vendor == vendor && this.product == product;
        }
    }
    static boolean canArm(boolean debug, StreamPolicy.Mode destination, boolean synthetic, boolean optedIn) {
        return debug && destination == StreamPolicy.Mode.LAB && !synthetic && optedIn;
    }
    static boolean canHold(boolean enabled, boolean publishing, boolean synthetic, Identity identity) {
        return enabled && publishing && !synthetic && identity != null;
    }
    static boolean canSelect(Identity original, Identity candidate, boolean manualSwitch, boolean sawDetach) {
        if (original == null || candidate == null) return false;
        // Automatic loss recovery never silently selects another camera model.
        // A deliberate swap allows a different model or a detached/replugged one.
        return manualSwitch ? !original.equals(candidate) || sawDetach : original.equals(candidate);
    }
    static boolean canStagePrivateRecovery(Identity original, Identity candidate,
                                           boolean manualSwitch, boolean sawDetach) {
        // For a deliberate swap, don't reopen any model until a scan sees the old model absent.
        return (!manualSwitch || sawDetach) && canSelect(original, candidate, manualSwitch, sawDetach);
    }
    static boolean expired(long now, long deadline) { return now >= deadline; }
    private CameraRecovery() {}
}
