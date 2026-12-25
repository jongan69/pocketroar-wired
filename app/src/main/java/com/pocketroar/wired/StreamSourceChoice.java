package com.pocketroar.wired;

import java.util.List;

/** Camera selection is explicit and immutable for an open preview/broadcast. */
enum StreamSourceChoice {
    PHONE_BACK("Phone back camera"), PHONE_FRONT("Phone front camera"), USB("External USB camera");
    final String label;
    StreamSourceChoice(String label) { this.label = label; }
    boolean phone() { return this != USB; }

    static StreamSourceChoice initial(boolean backAvailable, boolean frontAvailable, boolean usbAttached) {
        // Keep the already-connected wired workflow; otherwise prefer the rear phone camera.
        return usbAttached ? USB : (backAvailable || !frontAvailable ? PHONE_BACK : PHONE_FRONT);
    }

    record CaptureSize(int width, int height) {
        boolean landscape16x9() { return width > 0 && height > 0 && 9L * width == 16L * height; }
        long pixels() { return (long) width * height; }
    }

    // Use an actual supported 16:9 input (no stretching or fabricated camera mode).
    // Prefer 720p, then the largest lower mode; only use 1080p if no smaller mode exists.
    static CaptureSize captureSize(List<CaptureSize> available) {
        CaptureSize lower = null, higher = null;
        for (CaptureSize size : available) {
            if (size == null || !size.landscape16x9() || size.width() > 1920 || size.height() > 1080
                || size.width() % 2 != 0 || size.height() % 2 != 0) continue;
            if (size.width() == StreamPolicy.WIDTH && size.height() == StreamPolicy.HEIGHT) return size;
            if (size.width() < StreamPolicy.WIDTH) {
                if (lower == null || size.pixels() > lower.pixels()) lower = size;
            } else if (higher == null || size.pixels() < higher.pixels()) higher = size;
        }
        return lower == null ? higher : lower;
    }
}
