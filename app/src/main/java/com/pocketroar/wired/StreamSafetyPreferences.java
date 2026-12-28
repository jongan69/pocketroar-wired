package com.pocketroar.wired;

import java.util.Map;

/** Non-secret settings only. An absent value gets the current default; an
 * explicit old value is never overwritten by a default migration. */
record StreamSafetyPreferences(boolean adaptiveBitrate, boolean keepAlive, boolean phoneFallback, boolean labAdaptive) {
    static final String ADAPTIVE = "adaptiveBitrate";
    static final String LAB_ADAPTIVE = "adaptiveLabExperiment";
    static final String KEEP_ALIVE = "keepCameraRecovery";
    static final String PHONE_FALLBACK = "phoneCameraFallback";

    static StreamSafetyPreferences read(Map<String, ?> values) {
        return new StreamSafetyPreferences(
            readBoolean(values, ADAPTIVE, false),
            readBoolean(values, KEEP_ALIVE, true),
            readBoolean(values, PHONE_FALLBACK, false),
            readBoolean(values, LAB_ADAPTIVE, false));
    }

    private static boolean readBoolean(Map<String, ?> values, String key, boolean fallback) {
        Object value = values.get(key);
        // Malformed existing privacy settings cannot opt into new sensors.
        return value == null ? fallback : value instanceof Boolean choice && choice;
    }

    /** A dormant preference does not arm an unsupported production controller. */
    boolean privateAdaptiveEnabled(boolean engineering, StreamPolicy.Mode mode) {
        return labAdaptive && engineering && mode == StreamPolicy.Mode.LAB;
    }

    boolean recoveryEnabled(boolean engineering, boolean synthetic, StreamSourceChoice source) {
        return source == StreamSourceChoice.USB && CameraRecovery.canArm(engineering, synthetic, keepAlive);
    }
}
