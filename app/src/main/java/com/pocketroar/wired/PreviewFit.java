package com.pocketroar.wired;

/** Fits the fixed encoded aspect ratio inside the monitor without scaling the source. */
final class PreviewFit {
    record Size(int width, int height) {}

    static Size inside(int width, int height) {
        if (width <= 0 || height <= 0) return new Size(0, 0);
        if ((long) width * StreamPolicy.HEIGHT <= (long) height * StreamPolicy.WIDTH)
            return new Size(width, Math.max(1, (int) (((long) width * StreamPolicy.HEIGHT + StreamPolicy.WIDTH / 2) / StreamPolicy.WIDTH)));
        return new Size(Math.max(1, (int) (((long) height * StreamPolicy.WIDTH + StreamPolicy.HEIGHT / 2) / StreamPolicy.HEIGHT)), height);
    }

    private PreviewFit() {}
}
