package com.pocketroar.wired;

import java.util.List;

/** Capture dimensions are separate from the current 720p30 encoder output. */
record CameraProfile(String label, int width, int height) {
    static final int SONY_VENDOR = 0x054c;

    static CameraProfile forVendor(int vendorId) {
        // Preserve the physically qualified Sony path. DJI Pocket 4P documents
        // 1080p30 landscape webcam output; other UVC cameras are experimental.
        return vendorId == SONY_VENDOR
            ? new CameraProfile("Sony", 1280, 720)
            : new CameraProfile("UVC camera (experimental)", 1920, 1080);
    }

    /** Exact advertised MJPEG landscape capture modes, output encoder remains 720p30. */
    record Mode(int width, int height, int fps) {
        boolean safe() {
            return fps == StreamPolicy.FPS && width >= 640 && height >= 360
                && width <= 1920 && height <= 1080 && (long) width * 9 == (long) height * 16;
        }
    }

    Mode recoveryMode(List<Mode> advertised, Mode opened) {
        // Only this attachment's own advertised 30-fps MJPEG modes are eligible.
        // Keep a valid already-open mode without changing USB streaming; otherwise
        // prefer its initial profile, 720p bandwidth, then a bounded landscape mode.
        Mode preferred = new Mode(width, height, StreamPolicy.FPS);
        Mode output = new Mode(StreamPolicy.WIDTH, StreamPolicy.HEIGHT, StreamPolicy.FPS);
        if (advertised.isEmpty()) return preferred.equals(opened) ? opened : null;
        if (opened != null && opened.safe() && advertised.contains(opened)) return opened;
        if (advertised.contains(preferred)) return preferred;
        if (advertised.contains(output)) return output;
        return advertised.stream().filter(Mode::safe)
            .max(java.util.Comparator.comparingInt(m -> m.width() * m.height())).orElse(null);
    }

    boolean matches(int width, int height, int fps) {
        return this.width == width && this.height == height && fps == StreamPolicy.FPS;
    }
}
