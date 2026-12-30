package com.pocketroar.wired;

/**
 * One publish-session bitrate policy, independent of the private lab frame regulator.
 * No direct codec, network, audio, frame-rate, or lifecycle controls.
 * Inputs must be actual RootEncoder sender metrics timestamped at callback arrival.
 * A target is requested only after fresh evidence; it is not verified codec output.
 */
final class PublicAdaptiveVideoBitrate {
    static final int MIN_VIDEO_BPS = StreamPolicy.DEFAULT_VIDEO_FLOOR;
    private static final long MAX_STATS_AGE_MS = 3_000;
    private static final long PRESSURE_MS = 1_500;
    private static final long STEP_DOWN_COOLDOWN_MS = 5_000;
    private static final long RECOVERY_MS = 15_000;
    private static final int RATE_STEP = 100_000;

    private final int ceiling, minimumVideoBps;
    private int target, pending;
    private boolean unavailable;
    private long lastSample = -1, lastPoll = -1, lastRequest = -1;
    private long previousSent = -1, previousVideoDrops = -1, previousAudioDrops = -1;
    private long pressureSince = -1, cleanSince = -1;
    // Each real report describes the preceding sender interval. Keep only
    // the most recent 15 seconds of continuously low-queue, progressing,
    // loss-free evidence. Cap wire contribution at target to avoid a burst
    // hiding a long idle/low-motion interval.
    private record WireInterval(long start,long end,long bps) {}
    private final java.util.ArrayDeque<WireInterval> cleanWire = new java.util.ArrayDeque<>();

    PublicAdaptiveVideoBitrate(int ceiling) { this(ceiling, null); }

    PublicAdaptiveVideoBitrate(int ceiling, StreamPolicy.Mode mode) {
        minimumVideoBps = StreamPolicy.videoFloor(mode);
        if (ceiling < minimumVideoBps || ceiling > StreamPolicy.bitrate(2))
            throw new IllegalArgumentException("Invalid adaptive video ceiling");
        this.ceiling = target = ceiling;
    }

    int target() { return target; }
    boolean unavailable() { return unavailable; }

    private void resetClean() { cleanSince=-1; cleanWire.clear(); }
    private void resetEvidence() { pressureSince=-1; resetClean(); }
    private void recordClean(long sampleAt,long wireBitrate,long budget) {
        if(cleanSince<0){cleanSince=sampleAt;return;}
        long start=cleanWire.isEmpty()?cleanSince:cleanWire.peekLast().end();
        if(sampleAt<=start)return;
        cleanWire.addLast(new WireInterval(start,sampleAt,Math.min(budget,wireBitrate)));
        long floor=sampleAt-RECOVERY_MS;
        while(!cleanWire.isEmpty() && cleanWire.peekFirst().end()<=floor)cleanWire.removeFirst();
    }
    private boolean nearBudgetWindow(long sampleAt,long budget) {
        if(!elapsed(sampleAt,cleanSince,RECOVERY_MS))return false;
        long floor=sampleAt-RECOVERY_MS, duration=0, weighted=0;
        for(WireInterval interval:cleanWire) {
            long ms=interval.end()-Math.max(floor,interval.start());
            if(ms>0){duration+=ms;weighted+=ms*interval.bps();}
        }
        return duration==RECOVERY_MS && weighted >= (budget*8/10)*duration;
    }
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
        // Throughput alone never diagnoses congestion. A VBR sender's one-second
        // output legitimately oscillates; require near-budget throughput across
        // a full time-weighted clean window, not every individual sample.
        boolean clean = !loss && queuedBytes < high / 4 && advanced;
        if (bad) {
            resetClean();
            if (pressureSince < 0) pressureSince = sampleAt;
        } else if (clean) {
            pressureSince = -1;
            if(target<ceiling)recordClean(sampleAt,wireBitrate,wireBudget);
        } else {
            resetEvidence();
        }

        if (target > minimumVideoBps && elapsed(sampleAt, pressureSince, PRESSURE_MS) &&
            (lastRequest < 0 || elapsed(now, lastRequest, STEP_DOWN_COOLDOWN_MS))) {
            long reduced = (target * 3L / 4 / RATE_STEP) * RATE_STEP;
            return pending = (int) Math.max(minimumVideoBps, reduced);
        }
        if (target < ceiling && nearBudgetWindow(sampleAt,wireBudget) &&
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
