package com.pocketroar.wired;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public final class RecoveryMicrophoneRouteTest {
    private static final RecoveryMicrophoneRoute.Input PHONE = new RecoveryMicrophoneRoute.Input(2, RecoveryMicrophoneRoute.Kind.PHONE);
    private static final RecoveryMicrophoneRoute.Input USB = new RecoveryMicrophoneRoute.Input(17, RecoveryMicrophoneRoute.Kind.USB);
    private static final RecoveryMicrophoneRoute.Input RECONNECTED = new RecoveryMicrophoneRoute.Input(23, RecoveryMicrophoneRoute.Kind.USB);

    @Test public void prefersUsbOnlyWithRecoveredCameraAndReturnsAfterIdChanges() {
        var r = new RecoveryMicrophoneRoute();
        var phone = r.next(List.of(PHONE, USB), false, 0, false);
        assertEquals(PHONE,phone); r.applied(phone,true,0);
        var usb = r.next(List.of(PHONE, USB), true, 100, false);
        assertEquals(USB,usb); r.applied(usb,true,100);
        assertNull(r.next(List.of(PHONE,USB), true, 200, false));
        phone = r.next(List.of(PHONE), false, 300, false);
        assertEquals(PHONE,phone); r.applied(phone,true,300);
        assertNull(r.next(List.of(PHONE), true, 400, false)); // UAC can enumerate after video.
        assertEquals(RECONNECTED,r.next(List.of(PHONE,RECONNECTED), true, 500, false));
    }
    @Test public void retriesARejectedUsbPreferenceWithoutLeavingPhoneFallback() {
        var r = new RecoveryMicrophoneRoute();
        var target = r.next(List.of(PHONE,USB), true, 0, false);
        r.applied(target,false,0); r.fallbackApplied(PHONE,true);
        assertEquals(PHONE,r.accepted());
        assertNull(r.next(List.of(PHONE,USB),true,100,false));
        assertEquals(USB,r.next(List.of(PHONE,USB),true,RecoveryMicrophoneRoute.RETRY_MS,false));
    }
    @Test public void doesNotSwitchToWrongExternalInputWhenMultipleInputsAreAmbiguous() {
        var r = new RecoveryMicrophoneRoute();
        assertEquals(PHONE,r.next(List.of(PHONE,USB,RECONNECTED), true,0,false));
        r.applied(USB,true,1); // Previously selected camera mic stays preferred when a second input appears.
        assertNull(r.next(List.of(PHONE,USB,RECONNECTED), true,2,false));
        assertEquals(PHONE,r.next(List.of(PHONE,USB,RECONNECTED),false,3,false));
    }
    @Test public void explicitRefreshCanReapplyPreferenceAndDefaultIsSafe() {
        var r = new RecoveryMicrophoneRoute();
        assertEquals(RecoveryMicrophoneRoute.DEFAULT,r.next(List.of(),false,0,false));
        r.applied(USB,true,1);
        assertEquals(USB,r.next(List.of(PHONE,USB),true,2,true));
        assertNull(r.next(List.of(PHONE,USB),true,2,false));
    }
    @Test public void removalFallsBackEvenBeforeCameraSlate() {
        var r=new RecoveryMicrophoneRoute();r.applied(USB,true,0);
        assertEquals(PHONE,r.next(List.of(PHONE),true,1,false));
    }
}
