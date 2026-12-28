package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SessionOutputTest {
    @Test public void encoderOutputIsFixedByPreparationRotationNotUiOrientation() {
        var landscape = StreamPolicy.Output.LANDSCAPE;
        var portrait = StreamPolicy.Output.PORTRAIT;
        assertEquals(1280,landscape.width()); assertEquals(720,landscape.height()); assertEquals(0,landscape.rotation());
        assertEquals(720,portrait.width()); assertEquals(1280,portrait.height()); assertEquals(90,portrait.rotation());
        assertTrue(landscape.acceptsBaseSource(1280,720,30,0));
        assertFalse(landscape.acceptsBaseSource(1280,720,30,90));
        assertTrue(portrait.acceptsBaseSource(1280,720,30,90));
        assertFalse(portrait.acceptsBaseSource(720,1280,30,90));
        assertFalse(portrait.acceptsBaseSource(1280,720,25,90));
    }
    @Test public void previewFitsEachOutputWithoutStretching() {
        assertEquals(new PreviewFit.Size(320,180),PreviewFit.inside(320,500,StreamPolicy.Output.LANDSCAPE));
        assertEquals(new PreviewFit.Size(281,500),PreviewFit.inside(320,500,StreamPolicy.Output.PORTRAIT));
        assertEquals(new PreviewFit.Size(300,533),PreviewFit.inside(300,600,StreamPolicy.Output.PORTRAIT));
        assertEquals(new PreviewFit.Size(0,0),PreviewFit.inside(0,400,StreamPolicy.Output.PORTRAIT));
    }
    @Test public void portraitUvcCompositionKeepsCenterCropSquarePixelGeometry() {
        var full=PortraitFraming.centerCrop(1280,720,1280,720);
        assertEquals(new PortraitFraming.Crop(0,0,1,1),full);
        var crop=PortraitFraming.centerCrop(1280,720,720,1280);
        assertEquals(0f,crop.bottom(),0f); assertEquals(1f,crop.top(),0f);
        assertEquals(.341796875,crop.left(),0.000001);
        assertEquals(.658203125,crop.right(),0.000001);
        assertEquals(720.0/1280,1280.0*(crop.right()-crop.left())/(720*(crop.top()-crop.bottom())),1e-6);
        var larger=PortraitFraming.centerCrop(1920,1080,720,1280);
        assertEquals(crop,larger); // Per camera negotiated resolutions retain aspect; output stable.
        assertThrows(IllegalArgumentException.class,()->PortraitFraming.centerCrop(0,720,720,1280));
    }
    @Test public void nativePhoneRotationIsFixedAndUnknownSensorFailsClosed() {
        assertEquals(90,PhoneOutputRotation.rotation(90,StreamPolicy.Output.PORTRAIT));
        assertEquals(270,PhoneOutputRotation.rotation(270,StreamPolicy.Output.PORTRAIT));
        assertEquals(0,PhoneOutputRotation.rotation(90,StreamPolicy.Output.LANDSCAPE));
        assertEquals(180,PhoneOutputRotation.rotation(270,StreamPolicy.Output.LANDSCAPE));
        assertFalse(PhoneOutputRotation.supported(0));
        assertThrows(IllegalArgumentException.class,()->PhoneOutputRotation.rotation(-1,StreamPolicy.Output.PORTRAIT));
    }
}
