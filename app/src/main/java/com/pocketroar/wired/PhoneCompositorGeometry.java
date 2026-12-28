package com.pocketroar.wired;

/** UV mesh in raw source coordinates. SurfaceTexture's producer matrix is applied
 * separately by the existing OES shader, after this logical output rotation/crop. */
final class PhoneCompositorGeometry {
    static float[] mesh(int rawW, int rawH, int rotation, int outW, int outH) {
        if (rotation != 0 && rotation != 90 && rotation != 180 && rotation != 270)
            throw new IllegalArgumentException("Quarter-turn required");
        boolean swaps = rotation == 90 || rotation == 270;
        PortraitFraming.Crop crop = PortraitFraming.centerCrop(swaps ? rawH : rawW,
            swaps ? rawW : rawH, outW, outH);
        float[] uv = {crop.left(),crop.bottom(),crop.right(),crop.bottom(),
            crop.left(),crop.top(),crop.right(),crop.top()};
        float[] result = new float[16];
        for(int i=0;i<4;i++) {
            float x=uv[2*i],y=uv[2*i+1];
            result[4*i]=i%2==0?-1:1;
            result[4*i+1]=i<2?-1:1;
            // Inverse of the desired clockwise display rotation in GL's y-up plane.
            switch(rotation) {
                case 90 -> { result[4*i+2]=1-y; result[4*i+3]=x; }
                case 180 -> { result[4*i+2]=1-x; result[4*i+3]=1-y; }
                case 270 -> { result[4*i+2]=y; result[4*i+3]=1-x; }
                default -> { result[4*i+2]=x; result[4*i+3]=y; }
            }
        }
        return result;
    }
    private PhoneCompositorGeometry() {}
}
