package com.pocketroar.wired;

/** Fits the fixed encoded aspect ratio inside the monitor without scaling the source. */
final class PreviewFit {
    record Size(int width, int height) {}

    static Size inside(int width, int height) { return inside(width, height, StreamPolicy.Output.LANDSCAPE); }

    static Size inside(int width, int height, StreamPolicy.Output output) {
        if (width <= 0 || height <= 0) return new Size(0, 0);
        if ((long) width * output.height() <= (long) height * output.width())
            return new Size(width, Math.max(1, (int) (((long) width * output.height() + output.width() / 2) / output.width())));
        return new Size(Math.max(1, (int) (((long) height * output.width() + output.height() / 2) / output.height())), height);
    }

    private PreviewFit() {}
}
