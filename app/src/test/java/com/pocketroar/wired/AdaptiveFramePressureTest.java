package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdaptiveFramePressureTest {
    @Test public void briefSpikeDoesNotChangeCadence() {
        var p=new AdaptiveFramePressure();
        assertEquals(30,p.update(500_000,3_500_000,0,0));
        assertEquals(30,p.update(0,3_500_000,0,0));
    }
    @Test public void sustainedPressureDropsRawFrameAdmissionInBounds() {
        var p=new AdaptiveFramePressure();
        for(int i=0;i<12;i++)p.update(500_000,3_500_000,i,i);
        assertEquals(5,p.requestedFps());
        for(int i=0;i<7;i++)assertEquals(5,p.update(0,800_000,11,11));
        assertEquals(7,p.update(0,800_000,11,11));
        for(int i=0;i<32;i++)p.update(0,800_000,11,11);
        assertEquals(30,p.requestedFps());
    }
    @Test public void modestQueuePressureDoesNotEnterEmergencyCadence() {
        var p=new AdaptiveFramePressure();
        for(int i=0;i<25;i++) p.update(130_000,3_500_000,0,0);
        assertEquals(10,p.requestedFps());
    }
    @Test public void audioDropsCountEvenIfQueueSnapshotHasDrained() {
        var p=new AdaptiveFramePressure();
        assertEquals(30,p.update(0,3_500_000,0,1));
        assertEquals(20,p.update(0,3_500_000,0,2));
    }
}
