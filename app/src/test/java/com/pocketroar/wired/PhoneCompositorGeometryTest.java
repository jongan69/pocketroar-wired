package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneCompositorGeometryTest {
    @Test public void portraitQuarterTurnKeepsFullSensorAndDistinctCorners() {
        assertArrayEquals(new float[]{-1,-1,1,0,1,-1,1,1,-1,1,0,0,1,1,0,1},
            PhoneCompositorGeometry.mesh(1280,720,90,720,1280),1e-6f);
        assertArrayEquals(new float[]{-1,-1,0,1,1,-1,0,0,-1,1,1,1,1,1,1,0},
            PhoneCompositorGeometry.mesh(1280,720,270,720,1280),1e-6f);
    }
    @Test public void landscapeAndRotatedCropDoNotStretch() {
        float[] direct=PhoneCompositorGeometry.mesh(1280,720,0,1280,720);
        assertArrayEquals(new float[]{-1,-1,0,0,1,-1,1,0,-1,1,0,1,1,1,1,1},direct,1e-6f);
        float[] crop=PhoneCompositorGeometry.mesh(1280,720,90,1280,720);
        assertEquals(720f*720/(1280f*1280),crop[2]-crop[10],1e-6f);
        assertEquals(1,crop[7]-crop[3],1e-6f);
        assertArrayEquals(new float[]{-1,-1,1,1,1,-1,0,1,-1,1,1,0,1,1,0,0},
            PhoneCompositorGeometry.mesh(1280,720,180,1280,720),1e-6f);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsUnsupportedRotation() {
        PhoneCompositorGeometry.mesh(1280,720,45,720,1280);
    }
}
