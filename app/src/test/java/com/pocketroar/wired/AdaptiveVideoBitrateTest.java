package com.pocketroar.wired;

import com.pedro.common.StreamingStatsReport;
import com.pedro.common.Throughput;
import org.junit.Test;
import static org.junit.Assert.*;

public class AdaptiveVideoBitrateTest {
    private static StreamingStatsReport sample(long bps, long queued, Throughput throughput) {
        return new StreamingStatsReport(bps / 8, queued, 100_000, 0f, throughput, bps, bps);
    }
    @Test public void lowMotionWithEmptyQueueDoesNotLowerTarget() {
        var controller = new AdaptiveVideoBitrate(3_500_000);
        for (int i = 0; i < 30; i++) {
            assertEquals(3_500_000, controller.update(sample(250_000, 0, Throughput.SUFFICIENT)));
        }
    }
    @Test public void congestedLinkReducesWithinVideoBoundsAndNewSessionStartsFresh() {
        var controller = new AdaptiveVideoBitrate(3_500_000);
        int after = controller.update(sample(1_500_000, 200_000, Throughput.INSUFFICIENT));
        assertTrue(after < 3_500_000);
        for (int i = 0; i < 20; i++) {
            after = controller.update(sample(100_000, 200_000, Throughput.INSUFFICIENT));
            assertTrue(after >= AdaptiveVideoBitrate.MIN_VIDEO_BPS);
            assertTrue(after <= 3_500_000);
        }
        assertEquals(3_500_000, new AdaptiveVideoBitrate(3_500_000).target());
    }
    @Test public void sustainedQueueProtectsAudioBudgetAgainstSuddenLinkDrop() {
        var controller = new AdaptiveVideoBitrate(3_500_000);
        controller.update(sample(3_000_000, 300_000, Throughput.INSUFFICIENT));
        int limited = controller.update(sample(1_300_000, 300_000, Throughput.INSUFFICIENT));
        assertTrue(limited <= 848_000 && limited >= AdaptiveVideoBitrate.MIN_VIDEO_BPS);
        for(int i=0;i<3;i++) assertTrue(controller.update(sample(5_000_000,0,Throughput.SUFFICIENT)) <= limited);
        assertTrue(controller.update(sample(5_000_000,0,Throughput.SUFFICIENT)) <= limited + 100_000);
    }
    @Test public void recoveryDoesNotImmediatelyJumpBackToPreset() {
        var controller = new AdaptiveVideoBitrate(4_500_000);
        int reduced = controller.update(sample(2_000_000, 300_000, Throughput.INSUFFICIENT));
        for (int i = 0; i < 3; i++) assertEquals(reduced, controller.update(sample(2_000_000, 0, Throughput.SUFFICIENT)));
        int next = controller.update(sample(2_000_000, 0, Throughput.SUFFICIENT));
        assertTrue(next > reduced && next < 4_500_000);
    }
}
