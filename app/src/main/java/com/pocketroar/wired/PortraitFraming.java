package com.pocketroar.wired;

/** Center crop in normalized unrotated source coordinates, no non-uniform stretch. */
final class PortraitFraming {
    record Crop(float left, float bottom, float right, float top) {}
    static Crop centerCrop(int sourceWidth, int sourceHeight, int outputWidth, int outputHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0 || outputWidth <= 0 || outputHeight <= 0)
            throw new IllegalArgumentException("Invalid source/output dimensions");
        double source = (double) sourceWidth / sourceHeight;
        double target = (double) outputWidth / outputHeight;
        float x = (float) Math.min(1.0, target / source), y = (float) Math.min(1.0, source / target);
        return new Crop((1-x)/2, (1-y)/2, (1+x)/2, (1+y)/2);
    }
    private PortraitFraming() {}
}
