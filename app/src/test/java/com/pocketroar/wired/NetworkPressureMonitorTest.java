package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class NetworkPressureMonitorTest {
    private static final int TARGET=3_500_000;
    private static final long BAD=350_000;
    private static NetworkPressureMonitor.Status sample(NetworkPressureMonitor m,long now,long queue,long video,long audio){
        return m.observe(now,now,queue,TARGET,video,audio);
    }

    @Test public void lowMotionEmptyQueueDoesNotTriggerAndClearRequiresSustainedEvidence(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,sample(m,0,0,0,0));
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,sample(m,1000,0,0,0));
        assertEquals(NetworkPressureMonitor.Status.CLEAR,sample(m,4000,0,0,0));
        assertEquals(0,m.lowerTarget(4000,TARGET));
        assertEquals(0,m.estimatedQueueMs());
    }

    @Test public void sustainedQueueRequiresFreshRepeatedEvidenceAndSingleExplicitLowerRequest(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,0,0,0);sample(m,2000,0,0,0);sample(m,4000,0,0,0);
        assertEquals(NetworkPressureMonitor.Status.CLEAR,sample(m,5000,BAD,0,0));
        assertEquals(NetworkPressureMonitor.Status.CLEAR,m.observe(7000,5000,BAD,TARGET,0,0));
        assertEquals(NetworkPressureMonitor.Status.CONGESTED,sample(m,7100,BAD,0,0));
        assertTrue(m.estimatedQueueMs()>250);
        assertEquals(2_600_000,m.lowerTarget(7100,TARGET));
        assertEquals(2_600_000,m.lowerTarget(7100,TARGET)); // no automatic mutation
        m.requested(7100);
        assertEquals(0,m.lowerTarget(7101,2_600_000));
        sample(m,9000,BAD,0,0);sample(m,11000,BAD,0,0);sample(m,12099,BAD,0,0);
        assertEquals(0,m.lowerTarget(12099,2_600_000));
        sample(m,12100,BAD,0,0);
        assertEquals(1_900_000,m.lowerTarget(12100,2_600_000));
        assertEquals(800_000,m.lowerTarget(12100,900_000));
        assertEquals(0,m.lowerTarget(12100,800_000));
        m.codecUnavailable();
        assertEquals(0,m.lowerTarget(12100,TARGET));
    }

    @Test public void audioDropIsImmediatelyVisibleAndRecoversOnlyAfterCleanWindow(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,0,0,0);
        assertEquals(NetworkPressureMonitor.Status.AUDIO_DROPS,sample(m,1000,0,0,1));
        assertEquals(2_600_000,m.lowerTarget(1000,TARGET));
        assertEquals(NetworkPressureMonitor.Status.AUDIO_DROPS,sample(m,3000,0,0,1));
        assertEquals(NetworkPressureMonitor.Status.CONGESTED,sample(m,5000,0,0,1));
        assertEquals(NetworkPressureMonitor.Status.CLEAR,sample(m,7000,0,0,1));
        // Counter reset is not additional packet loss.
        assertEquals(NetworkPressureMonitor.Status.CLEAR,sample(m,8000,0,0,0));
        assertEquals(0,m.lowerTarget(8000,TARGET));
    }

    @Test public void staleUnknownCountersAndOutOfOrderEvidenceNeverAuthorizeRequest(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,BAD,0,0);
        sample(m,2000,BAD,0,0);
        assertEquals(NetworkPressureMonitor.Status.CONGESTED,m.status());
        assertEquals(0,m.lowerTarget(5001,TARGET)); // button may be clicked before next poll
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,m.observe(6000,2000,BAD,TARGET,0,0));
        assertEquals(-1,m.estimatedQueueMs());
        assertEquals(0,m.lowerTarget(6000,TARGET));
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,m.observe(7000,7000,0,TARGET,-1,0));
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,m.observe(6000,6000,BAD,TARGET,9,9));
        assertEquals(0,m.lowerTarget(7000,TARGET));
    }

    @Test public void separatedQueueSamplesDoNotProveContinuousCongestion(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,BAD,0,0);
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,sample(m,10_000,BAD,0,0));
        assertEquals(0,m.lowerTarget(10_000,TARGET));
        assertEquals(NetworkPressureMonitor.Status.CONGESTED,sample(m,12_000,BAD,0,0));
        assertEquals(2_600_000,m.lowerTarget(12_000,TARGET));
    }

    @Test public void separatedCleanSamplesDoNotProveRecoveryAfterPause(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,BAD,0,0);sample(m,2000,BAD,0,0);
        assertEquals(NetworkPressureMonitor.Status.CONGESTED,sample(m,3000,0,0,0));
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,sample(m,13_000,0,0,0));
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,sample(m,15_000,0,0,0));
        assertEquals(NetworkPressureMonitor.Status.CLEAR,sample(m,17_000,0,0,0));
    }

    @Test public void delayedQueueReportCannotInflateCleanWindow(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,0,0,0);
        assertEquals(NetworkPressureMonitor.Status.UNKNOWN,m.observe(5_000,2_000,0,TARGET,0,0));
        assertEquals(NetworkPressureMonitor.Status.CLEAR,m.observe(6_000,4_000,0,TARGET,0,0));
    }
    @Test public void freshAudioLossRemainsImmediatelyVisibleAfterTelemetryGap(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,0,0,0);
        assertEquals(NetworkPressureMonitor.Status.AUDIO_DROPS,sample(m,10_000,0,0,1));
        assertEquals(2_600_000,m.lowerTarget(10_000,TARGET));
    }
    @Test public void invalidQueueKeepsAudioWarningButDoesNotAuthorizeBitrateChange(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,0,0,0);
        assertEquals(NetworkPressureMonitor.Status.AUDIO_DROPS,m.observe(1000,1000,-1,TARGET,0,1));
        assertEquals(0,m.lowerTarget(1000,TARGET));
        assertEquals(NetworkPressureMonitor.Status.AUDIO_DROPS,sample(m,2000,0,0,1));
        assertEquals(2_600_000,m.lowerTarget(2000,TARGET));
    }

    @Test public void transientSingleVideoDropDoesNotMisrepresentOngoingCongestion(){
        NetworkPressureMonitor m=new NetworkPressureMonitor();
        sample(m,0,0,0,0);sample(m,2000,0,0,0);sample(m,4000,0,0,0);
        assertEquals(NetworkPressureMonitor.Status.CLEAR,sample(m,5000,0,1,0));
        assertEquals(NetworkPressureMonitor.Status.CLEAR,sample(m,6000,0,1,0));
        assertEquals(0,m.lowerTarget(6000,TARGET));
    }
}
