package com.pocketroar.wired;

import android.graphics.SurfaceTexture;
import com.pedro.encoder.input.sources.OrientationConfig;
import com.pedro.encoder.input.sources.video.VideoSource;

/** Holds RootEncoder's input surface without painting until the lab sender is ready. */
final class GatedSrtPatternSource extends VideoSource {
    private final PatternSource pattern;
    private SurfaceTexture waitingSurface;

    GatedSrtPatternSource(Runnable onFirstFrame) {
        pattern = new PatternSource(onFirstFrame);
    }

    @Override public boolean create(int width, int height, int fps, int rotation) {
        return pattern.init(width, height, fps, rotation);
    }

    @Override public OrientationConfig getOrientationConfig() {
        return pattern.getOrientationConfig();
    }

    @Override public synchronized void start(SurfaceTexture surface) {
        waitingSurface = surface;
    }

    synchronized void admitFrames() {
        if (waitingSurface == null) throw new IllegalStateException("Synthetic surface is not ready");
        pattern.start(waitingSurface);
    }

    @Override public synchronized boolean isRunning() {
        return waitingSurface != null;
    }

    @Override public synchronized void stop() {
        waitingSurface = null;
        pattern.stop();
    }

    @Override public void release() {
        stop();
    }
}
