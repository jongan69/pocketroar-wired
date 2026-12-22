package com.pocketroar.wired;

/** Experimental pre-encoder frame admission hysteresis. No encoded packet deletion. */
final class AdaptiveFramePressure {
    private static final int[] FPS = {30, 20, 15, 10, 7, 5};
    private static final int SOFT_FLOOR_LEVEL = 3;
    private static final int CLEAN_PROBE_SAMPLES = 4;
    private int level, bad, clean;
    private long previousVideoDrops, previousAudioDrops;

    int requestedFps() { return FPS[level]; }

    int update(long queueBytes, int requestedVideoBps, long videoDrops, long audioDrops) {
        boolean dropped = videoDrops > previousVideoDrops || audioDrops > previousAudioDrops;
        previousVideoDrops = videoDrops;
        previousAudioDrops = audioDrops;
        // Queue longer than 250ms of the requested wire budget is already late.
        long budget = Math.max(48_000, ((long) requestedVideoBps + StreamPolicy.MIC_BITS) / 32);
        if (dropped || queueBytes > budget) {
            clean = 0;
            // Emergency cadence is reserved for a substantial backlog or actual packet loss.
            int maxLevel = dropped || queueBytes > 4 * budget ? FPS.length - 1 : SOFT_FLOOR_LEVEL;
            if (++bad >= 2 && level < maxLevel) { level++; bad = 0; }
        } else if (queueBytes < budget / 4) {
            bad = 0;
            if (++clean >= CLEAN_PROBE_SAMPLES && level > 0) { level--; clean = 0; }
        } else {
            bad = 0; clean = 0;
        }
        return requestedFps();
    }
}
