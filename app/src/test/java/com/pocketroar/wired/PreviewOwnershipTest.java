package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
public class PreviewOwnershipTest {
    @Test public void staleSurfaceDestroyedCannotDetachNewMonitor(){
        var lease=new PreviewOwnership();Object discarded=new Object(), resumed=new Object();
        lease.attach(discarded);assertTrue(lease.isOwner(discarded));lease.attach(resumed);
        assertFalse(lease.detach(discarded));assertTrue(lease.isOwner(resumed));
        assertTrue(lease.detach(resumed));assertFalse(lease.detach(resumed));assertFalse(lease.isOwner(null));
    }
    @Test public void stopClearsAllMonitorAuthority(){
        var lease=new PreviewOwnership();Object token=new Object();lease.attach(token);lease.clear();assertFalse(lease.detach(token));
    }
}
