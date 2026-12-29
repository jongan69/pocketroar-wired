package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.pocketroar.wired.PhoneFallbackCoordinator.Action.*;
import static com.pocketroar.wired.PhoneFallbackCoordinator.Source.*;

public class PhoneFallbackCoordinatorTest {
    static final CameraRecovery.Identity A = new CameraRecovery.Identity("a",1,2,3);
    static final CameraRecovery.Identity B = new CameraRecovery.Identity("b",2,2,3);
    static PhoneFallbackCoordinator.Environment env(boolean visible, boolean permission, boolean type,
            CameraRecovery.Identity usb) {
        return new PhoneFallbackCoordinator.Environment(true, visible, permission, type, true, usb, usb != null);
    }
    @Test public void offAndMissingConsentOrPermissionNeverOpenPhone() {
        assertEquals(NONE, new PhoneFallbackCoordinator(false,0,30000).tick(env(true,true,true,null),0).action());
        var c = new PhoneFallbackCoordinator(true,0,30000);
        assertEquals(NONE,c.tick(env(true,false,true,null),0).action());
        assertEquals(NONE,c.tick(env(true,true,false,null),0).action());
        assertEquals(NONE,c.tick(env(false,true,true,null),0).action());
    }
    @Test public void phoneThenUsbRequiresRetirementAndFreshPresentation() {
        var c = new PhoneFallbackCoordinator(true,0,30000);
        var p = c.tick(env(true,true,true,null),0);
        assertEquals(START_PHONE,p.action());
        assertTrue(c.presented(p.epoch(),PHONE,null,1));
        assertEquals(RETIRE_INPUT,c.tick(env(false,true,true,A),2).action());
        assertEquals(NONE,c.tick(env(false,true,true,A),3).action());
        assertFalse(c.retired(p.epoch()+1,3));
        assertTrue(c.retired(p.epoch(),3));
        var u = c.tick(env(false,true,true,A),4);
        assertEquals(START_USB,u.action());
        assertFalse(c.presented(p.epoch(),PHONE,null,5));
        assertFalse(c.presented(u.epoch(),USB,B,5));
        assertTrue(c.presented(u.epoch(),USB,A,5));
    }
    @Test public void revokedPermissionAndTimeoutRetireNoNewInputUntilAck() {
        var c = new PhoneFallbackCoordinator(true,0,30000);
        var p = c.tick(env(true,true,true,null),0);
        assertEquals(RETIRE_INPUT,c.tick(env(true,false,true,null),1).action());
        assertFalse(c.presented(p.epoch(),PHONE,null,2));
        assertTrue(c.retired(p.epoch(),2));
        assertEquals(NONE,c.tick(env(true,true,true,null),1000).action());
        var q = c.tick(env(true,true,true,null),2001);
        assertEquals(START_PHONE,q.action());
        assertFalse(c.presented(q.epoch(),PHONE,null,14001));
        assertEquals(RETIRE_INPUT,c.tick(env(true,true,true,null),14001).action());
    }
    @Test public void usbFailureRetriesPhoneOnlyAfterActualCloseAndCooldown() {
        var c = new PhoneFallbackCoordinator(true,0,30000);
        var u = c.tick(env(true,true,true,A),0);
        assertEquals(START_USB,u.action());
        assertEquals(RETIRE_INPUT,c.failed(u.epoch(),2).action());
        assertTrue(c.retired(u.epoch(),3));
        var p = c.tick(env(true,true,true,A),4);
        assertEquals(START_PHONE,p.action());
        assertEquals(NONE,c.tick(env(true,true,true,A),1000).action());
        assertEquals(RETIRE_INPUT,c.tick(env(true,true,true,A),2002).action());
    }
    @Test public void cancelCannotRestartAfterRetirementAndExpiryDoesNotOpenNew() {
        var c = new PhoneFallbackCoordinator(true,0,30000);
        var p = c.tick(env(true,true,true,null),0);
        assertEquals(RETIRE_INPUT,c.cancel().action());
        assertTrue(c.retired(p.epoch(),2));
        assertEquals(STOP_RECOVERY,c.tick(env(true,true,true,A),3).action());
        assertEquals(NONE,c.tick(env(true,true,true,A),4).action());
        var d = new PhoneFallbackCoordinator(true,0,1000);
        var u = d.tick(env(true,true,true,A),0);
        assertEquals(START_USB,u.action());
        assertEquals(RETIRE_INPUT,d.tick(env(true,true,true,A),1000).action());
        assertEquals(STOP_RECOVERY,d.tick(env(true,true,true,A),1001).action());
        assertFalse(d.retired(u.epoch(),1002));
    }
    @Test public void subsequentRecoveryWindowCannotAdoptStalePhoneEpoch() {
        var first=new PhoneFallbackCoordinator(true,0,30000);
        var p=first.tick(env(true,true,true,null),0);
        assertTrue(first.presented(p.epoch(),PHONE,null,1));
        assertEquals(RETIRE_INPUT,first.failed(p.epoch(),2).action());
        assertTrue(first.retired(p.epoch(),3));
        var next=new PhoneFallbackCoordinator(true,40000,70000,first.epoch());
        var q=next.tick(env(true,true,true,null),40000);
        assertTrue(q.epoch()>p.epoch());
        assertFalse(next.presented(p.epoch(),PHONE,null,40001));
        assertFalse(next.retired(p.epoch(),40001));
        assertTrue(next.presented(q.epoch(),PHONE,null,40001));
    }
}
