package com.pocketroar.wired;

/**
 * One publish-session bitrate policy, independent of the private lab frame regulator.
 * No direct codec, network, audio, frame-rate, or lifecycle controls.
 * Inputs must be actual RootEncoder sender metrics timestamped at callback arrival.
 * A target is requested only after fresh evidence; it is not verified codec output.
 */
final class PublicAdaptiveVideoBitrate {
    static final int MIN_VIDEO_BPS = 800_000;
    private static final long MAX_STATS_AGE_MS = 3_000;
    private static final long PRESSURE_MS = 1_500;
    private static final long STEP_DOWN_COOLDOWN_MS = 5_000;
    private static final long RECOVERY_MS = 15_000;
    private static final int RATE_STEP = 100_000;

    private final int ceiling;
    private int target, pending;
    private boolean unavailable;
    private long lastSample = -1, lastPoll = -1, lastRequest = -1;
    private long previousSent = -1, previousVideoDrops = -1, previousAudioDrops = -1;
    private long pressureSince = -1, cleanSince = -1;

    PublicAdaptiveVideoBitrate(int ceiling) {
        if (ceiling < MIN_VIDEO_BPS || ceiling > StreamPolicy.bitrate(2))
            throw new IllegalArgumentException("Invalid adaptive video ceiling");
        this.ceiling = target = ceiling;
    }

    int target() { return target; }
    boolean unavailable() { return unavailable; }

    private void resetEvidence() { pressureSince = cleanSince = -1; }
    private static boolean elapsed(long now, long since, long interval) {
        return since >= 0 && now >= since && now - since >= interval;
    }

    /**
     * Returns zero (no change) or one requested target; apply it once on the
     * session owner thread, then call applied only if the codec call returned.
     * Repeated or stale sender reports never create sustained evidence.
     */
    int observe(long now, long sampleAt, long queuedBytes, long wireBitrate,
                long sentVideo, long droppedVideo, long droppedAudio) {
        if (unavailable || pending != 0 || now < 0 || now <= lastPoll) return 0;
        lastPoll = now;
        if (sampleAt < 0 || sampleAt > now || now - sampleAt > MAX_STATS_AGE_MS ||
            sampleAt < lastSample || queuedBytes < 0 || wireBitrate < 0 ||
            sentVideo < 0 || droppedVideo < 0 || droppedAudio < 0) {
            resetEvidence();
            return 0;
        }
        if (sampleAt == lastSample) return 0;
        boolean newEpoch = previousSent < 0 || sentVideo < previousSent ||
            droppedVideo < previousVideoDrops || droppedAudio < previousAudioDrops;
        boolean gap = lastSample >= 0 && sampleAt - lastSample > MAX_STATS_AGE_MS;
        boolean advanced = !newEpoch && sentVideo > previousSent;
        boolean loss = !newEpoch && (droppedVideo > previousVideoDrops || droppedAudio > previousAudioDrops);
        previousSent = sentVideo;
        previousVideoDrops = droppedVideo;
        previousAudioDrops = droppedAudio;
        lastSample = sampleAt;
        if (newEpoch || gap) {
            resetEvidence();
            return 0;
        }

        long wireBudget = (long) target + StreamPolicy.MIC_BITS;
        // 250 ms of requested wire budget, with a small low-rate floor.
        long high = Math.max(48_000L, wireBudget / 32);
        boolean bad = queuedBytes >= high || loss;
        // Throughput alone never diagnoses congestion. Upward probing needs
        // actual progressing video and near-budget output rather than an idle VBR scene.
        boolean clean = !loss && queuedBytes < high / 4 && advanced &&
            wireBitrate >= wireBudget * 8 / 10;
        if (bad) {
            cleanSince = -1;
            if (pressureSince < 0) pressureSince = sampleAt;
        } else if (clean) {
            pressureSince = -1;
            if (cleanSince < 0) cleanSince = sampleAt;
        } else {
            resetEvidence();
        }

        if (target > MIN_VIDEO_BPS && elapsed(sampleAt, pressureSince, PRESSURE_MS) &&
            (lastRequest < 0 || elapsed(now, lastRequest, STEP_DOWN_COOLDOWN_MS))) {
            long reduced = (target * 3L / 4 / RATE_STEP) * RATE_STEP;
            return pending = (int) Math.max(MIN_VIDEO_BPS, reduced);
        }
        if (target < ceiling && elapsed(sampleAt, cleanSince, RECOVERY_MS) &&
            (lastRequest < 0 || elapsed(now, lastRequest, RECOVERY_MS))) {
            int increment = Math.min(300_000, Math.max(RATE_STEP, target / 10));
            return pending = Math.min(ceiling, target + increment);
        }
        return 0;
    }

    /** A successful API return records the requested budget, not hardware acknowledgement. */
    void applied(long now, int requested) {
        if (unavailable || pending == 0 || requested != pending || now < lastPoll)
            throw new IllegalStateException("Invalid adaptive bitrate request acknowledgement");
        target = pending;
        pending = 0;
        lastRequest = now;
        resetEvidence();
    }

    /** A synchronous codec error permanently disables this policy for the current session. */
    void codecUnavailable() {
        unavailable = true;
        pending = 0;
        resetEvidence();
    }
}
