package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneCameraReleaseWitnessTest {
    @Test public void onlyExactPostCloseAvailabilityAfterUnavailablePasses(){
        var w=new PhoneCameraReleaseWitness();
        assertFalse(w.available("rear"));
        w.unavailable("rear");
        assertFalse(w.available("rear")); // pre-close availability invalidates prior unavailable
        w.unavailable("rear");
        w.closeRequested("rear");
        assertFalse(w.available("other"));
        assertTrue(w.available("rear"));
        assertFalse(w.available("rear"));
    }
    @Test public void unknownOrNeverOpenedRemainsHeld(){
        var w=new PhoneCameraReleaseWitness();w.closeRequested("rear");
        assertFalse(w.available("rear"));
        var unknown=new PhoneCameraReleaseWitness();unknown.unavailable("rear");unknown.closeRequested(null);
        assertFalse(unknown.available("rear"));
    }
}
