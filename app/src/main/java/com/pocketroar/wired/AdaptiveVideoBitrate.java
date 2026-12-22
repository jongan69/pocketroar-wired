package com.pocketroar.wired;

import com.pedro.common.StreamingStatsReport;
import com.pedro.library.util.QueueAwareBitrateAdapter;

/** Per-publish-session video budget, backed by the pinned encoder's queue-aware controller. */
final class AdaptiveVideoBitrate {
    static final int MIN_VIDEO_BPS = 800_000;
    private final int ceiling;
    private final QueueAwareBitrateAdapter adapter;
    private int target;

    AdaptiveVideoBitrate(int maximumVideoBps) {
        if (maximumVideoBps < MIN_VIDEO_BPS) throw new IllegalArgumentException("Invalid video budget");
        ceiling = maximumVideoBps;
        target = ceiling;
        // The sender measures combined video + audio throughput, not just video.
        int audio = StreamPolicy.MIC_BITS;
        adapter = new QueueAwareBitrateAdapter(ceiling + audio, MIN_VIDEO_BPS + audio,
            wireBps -> target = Math.max(MIN_VIDEO_BPS, Math.min(ceiling, wireBps - audio)));
    }

    int target() { return target; }

    int update(StreamingStatsReport report) {
        adapter.onStreamingStats(report);
        return target;
    }
}
