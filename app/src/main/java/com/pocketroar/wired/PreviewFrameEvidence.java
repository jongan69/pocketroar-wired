package com.pocketroar.wired;

/** One preview's producer timestamps; never infer readiness from elapsed time or a still image. */
final class PreviewFrameEvidence {
    private final long baseline;
    private long candidate;
    private boolean confirmed;

    PreviewFrameEvidence(long baseline) { this.baseline = baseline; }

    // Android timestamps belong to the latest acquired input image. Require
    // two strictly advancing, nonzero samples that differ from the pre-start
    // baseline. A repeat is not a new image; an invalid/backward sample resets
    // the pair rather than manufacturing progress. This is a one-shot witness.
    boolean observe(long timestamp) {
        if (confirmed) return false;
        if (timestamp <= 0 || timestamp == baseline) {
            candidate = 0;
            return false;
        }
        if (candidate == 0 || timestamp < candidate) {
            candidate = timestamp;
            return false;
        }
        if (timestamp == candidate) return false;
        confirmed = true;
        return true;
    }
}
