package com.pocketroar.wired;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public final class RecoveryMicrophoneRouteTest {
    private static final RecoveryMicrophoneRoute.Input PHONE = new RecoveryMicrophoneRoute.Input(2, RecoveryMicrophoneRoute.Kind.PHONE);
    private static final RecoveryMicrophoneRoute.Input USB = new RecoveryMicrophoneRoute.Input(17, RecoveryMicrophoneRoute.Kind.USB);
    private static final RecoveryMicrophoneRoute.Input RECONNECTED = new RecoveryMicrophoneRoute.Input(23, RecoveryMicrophoneRoute.Kind.USB);
    private static final RecoveryMicrophoneRoute.CameraAttachment SONY = new RecoveryMicrophoneRoute.CameraAttachment("sony/001", true, true);
    private static final RecoveryMicrophoneRoute.CameraAttachment DJI = new RecoveryMicrophoneRoute.CameraAttachment("dji/009", true, true);
    private static final RecoveryMicrophoneRoute.CameraAttachment NO_MIC = new RecoveryMicrophoneRoute.CameraAttachment("dji/no-uac", false, true);
    private static final RecoveryMicrophoneRoute.CameraAttachment AMBIGUOUS = new RecoveryMicrophoneRoute.CameraAttachment("sony/001", true, false);

    @Test public void prefersAttributedUsbOnlyAfterCameraPresentedAndReturnsAfterIdChanges() {
        var r = new RecoveryMicrophoneRoute();
        var phone = r.next(List.of(PHONE, USB), (RecoveryMicrophoneRoute.CameraAttachment)null, 0, false);
        assertEquals(PHONE,phone); r.applied(phone,true,0);
        var usb = r.next(List.of(PHONE, USB), SONY, 100, false);
        assertEquals(USB,usb); r.applied(usb,true,100);
        assertNull(r.next(List.of(PHONE,USB), SONY, 200, false));
        phone = r.next(List.of(PHONE), (RecoveryMicrophoneRoute.CameraAttachment)null, 300, false);
        assertEquals(PHONE,phone); r.applied(phone,true,300);
        assertNull(r.next(List.of(PHONE), DJI, 400, false)); // UAC can enumerate after video.
        assertEquals(RECONNECTED,r.next(List.of(PHONE,RECONNECTED), DJI, 500, false));
    }
    @Test public void retriesARejectedUsbPreferenceWithoutLeavingPhoneFallback() {
        var r = new RecoveryMicrophoneRoute();
        var target = r.next(List.of(PHONE,USB), SONY, 0, false);
        r.applied(target,false,0); r.fallbackApplied(PHONE,true);
        assertEquals(PHONE,r.accepted());
        assertNull(r.next(List.of(PHONE,USB),SONY,100,false));
        assertEquals(USB,r.next(List.of(PHONE,USB),SONY,RecoveryMicrophoneRoute.RETRY_MS,false));
        assertEquals(USB,r.next(List.of(PHONE,USB),SONY,100,true)); // device callback can refresh
    }
    @Test public void ambiguityDisqualifiesPreviouslyPreferredUsbEvenOnSameCamera() {
        var r = new RecoveryMicrophoneRoute();
        assertEquals(USB,r.next(List.of(PHONE,USB), SONY,0,false));r.applied(USB,true,0);
        assertEquals(PHONE,r.next(List.of(PHONE,USB,RECONNECTED), SONY,2,false));
        r.applied(PHONE,true,2);
        assertNull(r.next(List.of(PHONE,USB), AMBIGUOUS,3,false));
        assertEquals(USB,r.next(List.of(PHONE,USB), SONY,4,false));
    }
    @Test public void retiredUsbIdCannotBeReassignedToNewCameraUntilRemoval() {
        var r = new RecoveryMicrophoneRoute();
        assertEquals(USB,r.next(List.of(PHONE,USB),SONY,0,false));r.applied(USB,true,0);
        var loss=r.next(List.of(PHONE,USB),(RecoveryMicrophoneRoute.CameraAttachment)null,10,false);
        assertEquals(PHONE,loss);r.applied(loss,true,10);
        assertNull(r.next(List.of(PHONE,USB),DJI,20,false)); // stale Sony port, despite new DJI video
        assertEquals(PHONE,r.next(List.of(PHONE,USB),DJI,25,true));
        assertNull(r.next(List.of(PHONE),DJI,30,false)); // old port disappears
        assertEquals(USB,r.next(List.of(PHONE,USB),DJI,40,false)); // same ID may now be reused
    }
    @Test public void exactRemovalCallbackAllowsRapidSameIntegerIdReuseAcrossCameras() {
        var r = new RecoveryMicrophoneRoute();
        var first=r.next(List.of(PHONE,USB),SONY,1,false);r.applied(first,true,1);
        r.removedUsbInput(USB.id()); // old Android port removed before the next poll
        assertNull(r.accepted());
        // A fresh camera's port already reused the ID before we saw an absent poll.
        var fallback=r.next(List.of(PHONE,USB),(RecoveryMicrophoneRoute.CameraAttachment)null,2,false);
        assertEquals(PHONE,fallback);r.applied(fallback,true,2);
        assertEquals(USB,r.next(List.of(PHONE,USB),DJI,3,false));r.applied(USB,true,3);
        // A callback from earlier Sony epoch does not certify the next swap.
        var third=new RecoveryMicrophoneRoute.CameraAttachment("third/007",true,true);
        assertEquals(PHONE,r.next(List.of(PHONE,USB),third,4,false));
    }
    @Test public void unrelatedRemovedIdDoesNotUnblockRetiredUsb() {
        var r = new RecoveryMicrophoneRoute();
        var first=r.next(List.of(PHONE,USB),SONY,1,false);r.applied(first,true,1);
        var fallback=r.next(List.of(PHONE,USB),(RecoveryMicrophoneRoute.CameraAttachment)null,2,false);
        r.applied(fallback,true,2);
        r.removedUsbInput(RECONNECTED.id());
        assertNull(r.next(List.of(PHONE,USB),DJI,3,false));
    }
    @Test public void oldUsbDisappearsAndFreshPortCanAppearBeforeVideo() {
        var r = new RecoveryMicrophoneRoute();
        var first=r.next(List.of(PHONE,USB),SONY,1,false);r.applied(first,true,1);
        var loss=r.next(List.of(PHONE,USB),(RecoveryMicrophoneRoute.CameraAttachment)null,2,false);r.applied(loss,true,2);
        assertNull(r.next(List.of(PHONE),(RecoveryMicrophoneRoute.CameraAttachment)null,3,false));
        assertNull(r.next(List.of(PHONE,RECONNECTED),(RecoveryMicrophoneRoute.CameraAttachment)null,4,false));
        assertEquals(RECONNECTED,r.next(List.of(PHONE,RECONNECTED),DJI,5,false));
    }
    @Test public void directAttachmentChangeCannotReusePreviouslyObservedUsbWithoutRemoval() {
        var r = new RecoveryMicrophoneRoute();
        var first=r.next(List.of(PHONE,USB),SONY,1,false);r.applied(first,true,1);
        var fallback=r.next(List.of(PHONE,USB),DJI,2,false);assertEquals(PHONE,fallback);r.applied(fallback,true,2);
        assertNull(r.next(List.of(PHONE,USB,RECONNECTED),DJI,3,false));
        assertEquals(RECONNECTED,r.next(List.of(PHONE,RECONNECTED),DJI,4,false));
    }
    @Test public void noCameraMicrophoneOrUnrelatedHeadsetOrPresenceOnlyStaysOnPhone() {
        var r = new RecoveryMicrophoneRoute();
        assertEquals(PHONE,r.next(List.of(PHONE,USB), NO_MIC,0,false));r.applied(PHONE,true,0);
        assertNull(r.next(List.of(PHONE,USB), AMBIGUOUS,1,false));
        assertNull(r.next(List.of(PHONE,USB), true,2,false)); // no attachment evidence
        assertNull(r.next(List.of(PHONE,USB), new RecoveryMicrophoneRoute.CameraAttachment("",true,true),3,false));
    }
    @Test public void defaultRemainsExplicitlyUnknownWhenNoPhoneMicExists() {
        var r = new RecoveryMicrophoneRoute();
        assertEquals(RecoveryMicrophoneRoute.DEFAULT,r.next(List.of(),false,0,false));
        r.applied(RecoveryMicrophoneRoute.DEFAULT,true,0);
        assertEquals(RecoveryMicrophoneRoute.DEFAULT,r.next(List.of(USB),NO_MIC,1,true));
        assertNull(r.next(List.of(USB),DJI,2,false)); // old unassociated port is retired
        assertNull(r.next(List.of(),DJI,3,false));
        assertEquals(RECONNECTED,r.next(List.of(RECONNECTED),DJI,4,false));
    }
    @Test public void videoOnlyLossWithSamePhysicallyAttachedCameraCannotRetireItsMic() {
        var camera = new CameraRecovery.Identity("usb/001", 17, 0x054c, 1);
        var recovery = new CameraRecovery(0);
        var route = new RecoveryMicrophoneRoute();
        var devices = List.of(new UsbCaptureTopology.Device(camera, true, true));
        assertNull(RecoveryMicrophoneRoute.attachedCamera(recovery, id -> UsbCaptureTopology.presented(devices, id)));
        recovery.beginAttempt(camera,0);
        assertTrue(recovery.presented(camera,100));
        var attached = RecoveryMicrophoneRoute.attachedCamera(recovery, id -> UsbCaptureTopology.presented(devices, id));
        assertEquals(USB,route.next(List.of(PHONE,USB),attached,100,false));route.applied(USB,true,100);
        assertTrue(recovery.cameraLost(true,200)); // video stalled, but host topology is unchanged
        var stillAttached = RecoveryMicrophoneRoute.attachedCamera(recovery, id -> UsbCaptureTopology.presented(devices, id));
        assertEquals(attached, stillAttached);
        assertNull(route.next(List.of(PHONE,USB),stillAttached,200,false));
        recovery.beginAttempt(camera,2200);
        assertTrue(recovery.presented(camera,2300));
        var restored = RecoveryMicrophoneRoute.attachedCamera(recovery, id -> UsbCaptureTopology.presented(devices, id));
        assertEquals(attached,restored);
        assertEquals(USB,route.accepted());
        assertNull(route.next(List.of(PHONE,USB),restored,2300,false));
        recovery.close();
        assertNull(RecoveryMicrophoneRoute.attachedCamera(recovery, id -> UsbCaptureTopology.presented(devices, id)));
    }

    @Test public void physicallyDifferentCameraCannotCertifyStillListedOldAudioPort() {
        var oldCamera = new CameraRecovery.Identity("usb/001", 17, 0x054c, 1);
        var nextCamera = new CameraRecovery.Identity("usb/002", 23, 0x1234, 2);
        var recovery = new CameraRecovery(0);
        var route = new RecoveryMicrophoneRoute();
        var oldDevices = List.of(new UsbCaptureTopology.Device(oldCamera, true, true));
        var nextDevices = List.of(new UsbCaptureTopology.Device(nextCamera, true, true));
        recovery.beginAttempt(oldCamera,0);assertTrue(recovery.presented(oldCamera,100));
        var attached = RecoveryMicrophoneRoute.attachedCamera(recovery,id -> UsbCaptureTopology.presented(oldDevices,id));
        assertEquals(USB,route.next(List.of(PHONE,USB),attached,100,false));route.applied(USB,true,100);
        assertTrue(recovery.cameraLost(true,200));
        var gone = RecoveryMicrophoneRoute.attachedCamera(recovery,id -> UsbCaptureTopology.presented(nextDevices,id));
        assertNull(gone);
        assertEquals(PHONE,route.next(List.of(PHONE,USB),gone,200,false));route.applied(PHONE,true,200);
        recovery.beginAttempt(nextCamera,2200);assertTrue(recovery.presented(nextCamera,2300));
        var next = RecoveryMicrophoneRoute.attachedCamera(recovery,id -> UsbCaptureTopology.presented(nextDevices,id));
        assertNull(route.next(List.of(PHONE,USB),next,2300,false));
        route.removedUsbInput(USB.id());
        assertEquals(RECONNECTED,route.next(List.of(PHONE,RECONNECTED),next,2400,false));
    }

    @Test public void removalFallsBackEvenBeforeCameraSlate() {
        var r=new RecoveryMicrophoneRoute();r.next(List.of(PHONE,USB),SONY,0,false);r.applied(USB,true,0);
        assertEquals(PHONE,r.next(List.of(PHONE),SONY,1,false));
    }
}
