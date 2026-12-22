package com.pocketroar.wired;

import com.pedro.common.StreamingStatsReport;
import com.pedro.library.util.QueueAwareBitrateAdapter;

/** Per-publish-session video budget, backed by the pinned encoder's queue-aware controller. */
final class AdaptiveVideoBitrate {
    static final int MIN_VIDEO_BPS = 800_000;
    private static final int UPSTREAM_CEILING_PROBE_SECONDS = 15;
    private final int ceiling;
    private final QueueAwareBitrateAdapter adapter;
    private int upstreamTarget, safetyCap, congestedSamples, cleanSamples;

    AdaptiveVideoBitrate(int maximumVideoBps) {
        if (maximumVideoBps < MIN_VIDEO_BPS) throw new IllegalArgumentException("Invalid video budget");
        ceiling = maximumVideoBps;
        upstreamTarget = safetyCap = ceiling;
        // The sender measures combined video + audio throughput, not just video.
        int audio = StreamPolicy.MIC_BITS;
        adapter = new QueueAwareBitrateAdapter(ceiling + audio, MIN_VIDEO_BPS + audio, UPSTREAM_CEILING_PROBE_SECONDS,
            wireBps -> upstreamTarget = Math.max(MIN_VIDEO_BPS, Math.min(ceiling, wireBps - audio)));
    }

    int target() { return Math.min(upstreamTarget, safetyCap); }

    int update(StreamingStatsReport report) {
        int prior = target();
        adapter.onStreamingStats(report);
        // Only queue buildup indicates genuine pressure; low-motion send rate alone is not capacity.
        long threshold = Math.max(48_000, ((long)prior + StreamPolicy.MIC_BITS) * 150 / 8000);
        long queued = report.getQueueBytesOut();
        if (queued > threshold) {
            cleanSamples = 0;
            if (++congestedSamples >= 2) {
                // Fast attack when the upstream controller's smoothed estimate lags a sudden link drop.
                // Reserve AAC and protocol headroom before asking the video encoder to reduce rate.
                long wire = report.getBitrate();
                long measured = wire > 0 ? (wire * 8 / 10) - StreamPolicy.MIC_BITS - 64_000 : prior * 3L / 4;
                safetyCap = (int)Math.max(MIN_VIDEO_BPS, Math.min(safetyCap, Math.min(prior * 9L / 10, measured)));
                congestedSamples = 0;
            }
        } else if (queued < threshold / 4) {
            congestedSamples = 0;
            if (++cleanSamples >= 4) {
                // Additive/limited recovery, still bounded by upstream and user preset.
                safetyCap = (int)Math.min(ceiling, (long)safetyCap + Math.max(200_000,safetyCap / 5));
                cleanSamples = 0;
            }
        } else {
            congestedSamples = cleanSamples = 0;
        }
        return target();
    }
}
