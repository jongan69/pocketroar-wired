package com.pocketroar.wired;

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

    boolean matches(int width, int height, int fps) {
        return this.width == width && this.height == height && fps == StreamPolicy.FPS;
    }
}
