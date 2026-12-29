package com.pocketroar.wired;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public final class UsbCaptureTopologyTest {
    private final CameraRecovery.Identity a = new CameraRecovery.Identity("usb/a",1,1,1);
    private final CameraRecovery.Identity b = new CameraRecovery.Identity("usb/b",2,2,2);
    private final CameraRecovery.Identity audio = new CameraRecovery.Identity("usb/audio",3,3,3);
    private UsbCaptureTopology.Device device(CameraRecovery.Identity id, boolean video, boolean mic) {
        return new UsbCaptureTopology.Device(id,video,mic);
    }
    @Test public void unrelatedUsbWithoutCaptureDoesNotBlockCamera() {
        var selected=UsbCaptureTopology.presented(List.of(device(a,true,true),device(audio,false,false)),a);
        assertTrue(selected.hasCaptureInterface()); assertTrue(selected.uniqueCaptureAttachment());
    }
    @Test public void unrelatedMicrophoneOrCameraWithoutMicCannotBeAttributed() {
        var selected=UsbCaptureTopology.presented(List.of(device(a,true,false),device(audio,false,true)),a);
        assertFalse(selected.hasCaptureInterface()); assertFalse(selected.uniqueCaptureAttachment());
        selected=UsbCaptureTopology.presented(List.of(device(a,true,true),device(audio,false,true)),a);
        assertTrue(selected.hasCaptureInterface()); assertFalse(selected.uniqueCaptureAttachment());
    }
    @Test public void ambiguousOrReplacedCameraIsHeldUntilOwnPresentedIdentity() {
        assertNull(UsbCaptureTopology.presented(List.of(device(a,true,true),device(b,true,true)),a));
        assertNull(UsbCaptureTopology.presented(List.of(device(b,true,true)),a));
        assertTrue(UsbCaptureTopology.presented(List.of(device(b,true,true)),b).uniqueCaptureAttachment());
        assertNull(UsbCaptureTopology.presented(List.of(),b));
    }
}
