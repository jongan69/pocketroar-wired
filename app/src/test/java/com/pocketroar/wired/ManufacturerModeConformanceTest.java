package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

/** Published output capabilities, not enumerated descriptors or hardware certification. */
public final class ManufacturerModeConformanceTest {
    // Rates are twice fps, representing Sony's 12.5 fps without rounding.
    private record Mode(int width, int height, int twiceFps) {}
    private static final Mode[] SONY = {
        new Mode(1280,720,50), new Mode(1280,720,60),
        new Mode(1920,1080,50), new Mode(1920,1080,60),
        new Mode(1920,1080,100), new Mode(1920,1080,120),
        new Mode(3840,2160,25), new Mode(3840,2160,30),
        new Mode(3840,2160,50), new Mode(3840,2160,60)
    };
    private static final int[][] DJI_DIMENSIONS = {
        {1920,1080},{1080,1920},{3840,2160},{1728,3072}
    };

    @Test public void sonyUsb2SelectedProfileIsExactlyOneOfDocumentedModes() {
        CameraProfile selected = CameraProfile.forVendor(CameraProfile.SONY_VENDOR);
        int supported = 0;
        for (Mode m : SONY) {
            boolean expected = m.width == 1280 && m.height == 720 && m.twiceFps == 60;
            if ((m.twiceFps & 1) != 0) {
                assertFalse(selected.matches(m.width,m.height,m.twiceFps/2));
                assertFalse(selected.matches(m.width,m.height,m.twiceFps/2+1));
                continue;
            }
            boolean actual=selected.matches(m.width,m.height,m.twiceFps/2);
            assertEquals(expected,actual);
            if(actual) supported++;
        }
        assertEquals(1,supported);
    }

    @Test public void djiPublishedOutputMatrixIsNotInternalRecordingMatrix() {
        // No official VID/PID is assumed; this is the app's generic non-Sony path.
        CameraProfile generic = CameraProfile.forVendor(1);
        int supported=0;
        for(int[] dims:DJI_DIMENSIONS) for(int fps:new int[]{24,25,30}) {
            boolean actual=generic.plan(java.util.List.of(new CameraProfile.Mode(dims[0],dims[1],fps)), null) != null;
            assertEquals(dims[0]==1920 && dims[1]==1080 && fps==30,actual);
            if(actual) supported++;
        }
        assertEquals(1,supported);
        for(int[] dims:DJI_DIMENSIONS) for(int fps:new int[]{48,50,60}) {
            assertNull("Internal recording rate is not an accepted output rate",generic.plan(java.util.List.of(new CameraProfile.Mode(dims[0],dims[1],fps)),null));
        }
    }

    @Test public void broadcastOutputIsNotCameraInputSpec() {
        assertEquals(1280,StreamPolicy.WIDTH);
        assertEquals(720,StreamPolicy.HEIGHT);
        assertEquals(30,StreamPolicy.FPS);
        var generic = CameraProfile.forVendor(1);
        assertTrue(generic.matches(1280,720,30)); // lower-bandwidth request only
        var hd = new CameraProfile.Mode(1920,1080,30);
        assertEquals(hd,generic.plan(java.util.List.of(hd),null).first());
        assertNull(generic.plan(java.util.List.of(),hd)); // no advertised support
    }
}
