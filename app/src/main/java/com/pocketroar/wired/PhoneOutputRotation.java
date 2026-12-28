package com.pocketroar.wired;

/** Fixed Camera2 sensor orientation relative to selected output, not changing device UI rotation. */
final class PhoneOutputRotation {
    static boolean supported(int sensorToPortrait) {
        // Only a landscape sensor buffer with a known quarter-turn into natural
        // handset portrait is supported by this path. Fail instead of stretch.
        return sensorToPortrait == 90 || sensorToPortrait == 270;
    }
    static int rotation(int sensorToPortrait, StreamPolicy.Output output) {
        if (!supported(sensorToPortrait)) throw new IllegalArgumentException("Unknown camera sensor orientation");
        // Camera capture contract remains landscape 16:9. The standard handset
        // landscape mounting uses 90 degrees from its natural portrait orientation.
        return (sensorToPortrait + (output.portrait() ? 0 : 270)) % 360;
    }
    private PhoneOutputRotation() {}
}
