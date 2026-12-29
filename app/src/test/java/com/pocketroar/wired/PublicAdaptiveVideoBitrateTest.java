package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PublicAdaptiveVideoBitrateTest {
    private static final int CEILING = 3_500_000;
    private static int sample(PublicAdaptiveVideoBitrate a,long t,long queue,long wire,long sent,long video,long audio) {
        return a.observe(t,t,queue,wire,sent,video,audio);
    }
    private static int lower(PublicAdaptiveVideoBitrate a) {
        assertEquals(0,sample(a,0,200_000,1_000_000,0,0,0));
        assertEquals(0,sample(a,1000,200_000,1_000_000,10,0,0));
        assertEquals(0,sample(a,2000,200_000,1_000_000,20,0,0));
        int next=sample(a,3000,200_000,1_000_000,30,0,0);
        assertEquals(2_600_000,next);
        assertEquals(CEILING,a.target()); // proposal not a codec acknowledgement
        a.applied(3000,next);
        return next;
    }
    @Test public void sustainedQueueDownHysteresisAndExternalAppliedState() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        lower(a);
        assertEquals(2_600_000,a.target());
        for(int t=4;t<8;t++) assertEquals(0,sample(a,t*1000L,200_000,1_000_000,t*10L,0,0));
        assertEquals(1_900_000,sample(a,8000,200_000,1_000_000,80,0,0));
    }
    @Test public void lowMotionThroughputDoesNotReduceOrInventCapacity() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        for(int t=0;t<120;t++) assertEquals(0,sample(a,t*1000L,0,100_000,t*10L,0,0));
        assertEquals(CEILING,a.target());
        a=new PublicAdaptiveVideoBitrate(CEILING);
        lower(a);
        for(int t=4;t<120;t++) assertEquals(0,sample(a,t*1000L,0,100_000,t*10L,0,0));
        assertEquals(2_600_000,a.target());
    }
    @Test public void isolatedSpikeDoesNotReduce() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        sample(a,0,0,CEILING,0,0,0);
        sample(a,1000,300_000,CEILING,10,0,0);
        assertEquals(0,sample(a,2000,0,CEILING,20,0,0));
        assertEquals(0,sample(a,3000,300_000,CEILING,30,0,0));
        assertEquals(0,sample(a,4000,0,CEILING,40,0,0));
    }
    @Test public void duplicateStaleOutOfOrderAndGappedReportsCannotCreatePressure() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        sample(a,0,200_000,1_000_000,0,0,0);
        sample(a,1000,200_000,1_000_000,10,0,0);
        assertEquals(0,a.observe(2000,1000,200_000,1_000_000,20,0,0));
        assertEquals(0,a.observe(3000,1000,200_000,1_000_000,30,0,0));
        assertEquals(0,a.observe(5000,1000,200_000,1_000_000,40,0,0));
        assertEquals(0,sample(a,6000,200_000,1_000_000,50,0,0));
        assertEquals(0,a.observe(7000,5000,200_000,1_000_000,60,0,0));
        assertEquals(0,sample(a,8000,200_000,1_000_000,70,0,0));
    }
    @Test public void realRepeatedDropCountersCauseBoundedReliefWithoutLowWireGuess() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        sample(a,0,0,2_000_000,100,10,2);
        sample(a,1000,0,2_000_000,110,10,3);
        sample(a,2000,0,2_000_000,120,11,3);
        assertEquals(2_600_000,sample(a,3000,0,2_000_000,130,11,4));
    }
    @Test public void counterResetDoesNotFabricateDrops() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        sample(a,0,0,CEILING,100,50,20);
        sample(a,1000,0,CEILING,0,0,0);
        for(int t=2;t<15;t++) assertEquals(0,sample(a,t*1000L,0,CEILING,t*10L,0,0));
    }
    @Test public void actualCleanProgressGentlyRecoversNeverAboveOwnerCeiling() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        lower(a);
        for(int t=4;t<19;t++) assertEquals(0,sample(a,t*1000L,0,3_000_000,t*10L,0,0));
        int next=sample(a,19000,0,3_000_000,190,0,0);
        assertEquals(2_860_000,next);
        a.applied(19000,next);
        assertEquals(2_860_000,a.target());
        for(int t=20;t<120;t++) {
            int change=sample(a,t*1000L,0,4_000_000,t*10L,0,0);
            if(change!=0)a.applied(t*1000L,change);
            assertTrue(a.target()<=CEILING);
        }
        assertEquals(CEILING,a.target());
    }
    @Test public void actualVbrRecoveryTraceUsesFullCleanWindowNotInstantaneousThreshold() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);lower(a);
        // Sanitized actual private receiver wire reports after queue drained in
        // the failed 2026-12-28 run. No customer/provider data. All queue=0,
        // progressing sent video, unchanged drop counters; occasional rate dips.
        long[] wire={2722722,2816231,2246755,3548953,1988653,3260645,2232638,2985828,
            2218693,3262532,2119080,3141541,2291316,2560615,2445086,2132835,
            2968974,2698579,2515856,2046379,2265277};
        for(int i=0;i<15;i++)assertEquals(0,sample(a,4000L+i*1000,0,wire[i],40+i*30L,0,0));
        int next=sample(a,19000,0,wire[15],490,0,0);
        assertEquals(2_860_000,next);a.applied(19000,next);
        assertEquals(2_860_000,a.target());
    }
    @Test public void aSingleVeryHighBurstCannotHidePersistentLowMotion() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);lower(a);
        for(int t=4;t<120;t++) {
            long wire=t%15==14?Long.MAX_VALUE:100_000;
            assertEquals(0,sample(a,t*1000L,0,wire,t*30L,0,0));
        }
        assertEquals(2_600_000,a.target());
    }
    @Test public void briefQueueOrStaleReportResetsWindow() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);lower(a);
        for(int t=4;t<14;t++)assertEquals(0,sample(a,t*1000L,0,3_000_000,t*10L,0,0));
        assertEquals(0,sample(a,14000,30_000,3_000_000,140,0,0));
        for(int t=15;t<24;t++)assertEquals(0,sample(a,t*1000L,0,3_000_000,t*10L,0,0));
        assertEquals(0,a.observe(24000,19000,0,3_000_000,240,0,0));
        for(int t=25;t<40;t++)assertEquals(0,sample(a,t*1000L,0,3_000_000,t*10L,0,0));
        assertEquals(2_860_000,sample(a,40000,0,3_000_000,400,0,0));
    }
    @Test public void silentTelemetryGapRequiresAnEntireNewRecoveryWindow() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        lower(a);
        for(int t=4;t<=18;t++) assertEquals(0,sample(a,t*1000L,0,3_000_000,t*10L,0,0));
        // No reports for four seconds. The first fresh sample reestablishes
        // the counter baseline. Only the next one starts a clean window.
        for(int t=22;t<=37;t++) assertEquals(0,sample(a,t*1000L,0,3_000_000,t*10L,0,0));
        int next=sample(a,38000,0,3_000_000,380,0,0);
        assertEquals(2_860_000,next);
        assertEquals(2_600_000,a.target());
        a.applied(38000,next);
        assertEquals(next,a.target());
    }
    @Test public void noVideoProgressCannotRecoverEvenAtHighWireRate() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        lower(a);
        for(int t=4;t<60;t++) assertEquals(0,sample(a,t*1000L,0,5_000_000,30,0,0));
    }
    @Test public void repeatedPressureNeverRequestsBelowFloor() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        for(int t=0;t<75;t++) {
            int next=sample(a,t*1000L,500_000,0,t*10L,t,0);
            if(next!=0)a.applied(t*1000L,next);
            assertTrue(a.target()>=PublicAdaptiveVideoBitrate.MIN_VIDEO_BPS);
        }
        assertEquals(PublicAdaptiveVideoBitrate.MIN_VIDEO_BPS,a.target());
        assertEquals(0,sample(a,75000,500_000,0,750,75,0));
    }
    @Test public void codecFailureDoesNotChangeRequestedTargetOrRetry() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        sample(a,0,200_000,0,0,0,0);sample(a,1000,200_000,0,10,0,0);
        sample(a,2000,200_000,0,20,0,0);assertTrue(sample(a,3000,200_000,0,30,0,0)>0);
        a.codecUnavailable();assertTrue(a.unavailable());assertEquals(CEILING,a.target());
        for(int t=4;t<30;t++)assertEquals(0,sample(a,t*1000L,200_000,0,t*10L,0,0));
        assertEquals(CEILING,new PublicAdaptiveVideoBitrate(CEILING).target());
    }
    @Test public void invalidTelemetryAndBoundsAreFailClosed() {
        var a=new PublicAdaptiveVideoBitrate(CEILING);
        assertEquals(0,a.observe(1000,2000,200_000,1_000_000,10,0,0));
        assertEquals(0,a.observe(2000,2000,-1,1_000_000,20,0,0));
        assertEquals(0,a.observe(3000,3000,1,1_000_000,30,-1,0));
        assertThrows(IllegalArgumentException.class,()->new PublicAdaptiveVideoBitrate(1));
        assertThrows(IllegalArgumentException.class,()->new PublicAdaptiveVideoBitrate(Integer.MAX_VALUE));
        assertThrows(IllegalStateException.class,()->a.applied(4000,2_000_000));
    }
}
