package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExactCameraCloseFenceTest {
    @Test public void cancelBeforeOpenIsSafeButPendingOpenRequiresRealClose() {
        var f=new ExactCameraCloseFence<Object>();Object camera=new Object();
        assertTrue(f.safeWithoutCallback());f.submitted();assertFalse(f.safeWithoutCallback());
        assertFalse(f.closed(camera));assertTrue(f.delivered(camera));assertFalse(f.safeWithoutCallback());
        assertTrue(f.closed(camera));assertTrue(f.safeWithoutCallback());assertFalse(f.closed(camera));
    }
    @Test public void sameValueDifferentObjectAndStaleDeliveryNeverRelease() {
        var f=new ExactCameraCloseFence<String>();String a=new String("same"), b=new String("same");
        f.submitted();assertTrue(f.delivered(a));assertFalse(f.delivered(b));
        assertFalse(f.closed(b));assertFalse(f.rejected());assertFalse(f.safeWithoutCallback());
        assertTrue(f.closed(a));assertFalse(f.delivered(a));
    }
    @Test public void synchronousSubmissionRejectionOnlyBeforeDelivery() {
        var f=new ExactCameraCloseFence<Object>();f.submitted();
        assertTrue(f.rejected());assertTrue(f.safeWithoutCallback());assertFalse(f.rejected());
    }
}
