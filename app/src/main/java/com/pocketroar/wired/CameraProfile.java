package com.pocketroar.wired;

import java.util.List;

/** Capture dimensions are separate from the current 720p30 encoder output. */
record CameraProfile(String label, int width, int height) {
    static final int SONY_VENDOR = 0x054c;

    static CameraProfile forVendor(int vendorId) {
        // Keep Sony's physically qualified 720p path and start unknown UVC
        // devices at the same lower-bandwidth output dimensions. An advertised
        // 1080p-only device is still eligible through the negotiated plan.
        return vendorId == SONY_VENDOR
            ? new CameraProfile("Sony", 1280, 720)
            : new CameraProfile("UVC camera (experimental)", 1280, 720);
    }

    /** Exact advertised MJPEG landscape capture modes, output encoder remains 720p30. */
    record Mode(int width, int height, int fps) {
        boolean safe() {
            return fps == StreamPolicy.FPS && width >= 640 && height >= 360
                && width <= 1920 && height <= 1080 && (long) width * 9 == (long) height * 16;
        }
    }

    /** A finite per-attachment plan. No mode from a previous device is carried forward. */
    record Plan(Mode first, Mode fallback) {}

    Plan plan(List<Mode> advertised, Mode opened) {
        Mode preferred = new Mode(width, height, StreamPolicy.FPS);
        List<Mode> safe = advertised.stream().filter(Mode::safe).distinct().collect(java.util.stream.Collectors.toList());
        if (advertised.isEmpty()) return preferred.equals(opened) ? new Plan(opened, null) : null;
        if (safe.isEmpty()) return null;
        // Prefer output-sized capture even if the native library defaulted to 1080p.
        // If unavailable, keep the actual opened safe advertised mode; otherwise
        // choose the largest at-or-below output, then the smallest available above.
        java.util.Comparator<Mode> pixels = java.util.Comparator.comparingInt(m -> m.width() * m.height());
        Mode first = safe.contains(preferred) ? preferred
            : opened != null && opened.safe() && safe.contains(opened) ? opened
            : safe.stream().filter(m -> m.width() <= preferred.width()).max(pixels)
                .orElseGet(() -> safe.stream().min(pixels).orElseThrow());
        Mode fallback = safe.stream().filter(m -> !m.equals(first) && m.width() < first.width()).max(pixels)
            .orElseGet(() -> safe.stream().filter(m -> !m.equals(first)).min(pixels).orElse(null));
        return new Plan(first, fallback);
    }

    Mode recoveryMode(List<Mode> advertised, Mode opened) {
        Plan result = plan(advertised, opened);
        return result == null ? null : result.first();
    }

    /** Only one retry and no late witness from an invalidated preview epoch. */
    static final class ModeAttempt {
        private final Plan plan;
        private int epoch = 1;
        ModeAttempt(Plan plan) { this.plan = plan; }
        int epoch() { return epoch; }
        Mode current() { return epoch == 1 ? plan.first() : plan.fallback(); }
        boolean accepts(int witness) { return current() != null && epoch == witness; }
        boolean advance() {
            if (epoch != 1 || plan.fallback() == null) return false;
            epoch++;
            return true;
        }
    }

    boolean matches(int width, int height, int fps) {
        return this.width == width && this.height == height && fps == StreamPolicy.FPS;
    }
}
