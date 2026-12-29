package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveHealthTest {
    @Test public void priorSendingDoesNotStayGreenUntilTheWatchdogStops() {
        assertEquals(LiveHealth.VideoStatus.WAITING,LiveHealth.videoStatus(false,1000,1000));
        assertEquals(LiveHealth.VideoStatus.RECENT,LiveHealth.videoStatus(true,1000,3999));
        assertEquals(LiveHealth.VideoStatus.STALE,LiveHealth.videoStatus(true,1000,4000));
        assertEquals(LiveHealth.VideoStatus.STALE,LiveHealth.videoStatus(true,1000,8000));
        assertEquals(LiveHealth.VideoStatus.RECENT,LiveHealth.videoStatus(true,8100,8100));
        assertEquals(LiveHealth.VideoStatus.WAITING,LiveHealth.videoStatus(false,8100,9000));
    }

    @Test public void invalidTimeNeverClaimsRecentVideo() {
        assertEquals(LiveHealth.VideoStatus.STALE,LiveHealth.videoStatus(true,-1,1000));
        assertEquals(LiveHealth.VideoStatus.STALE,LiveHealth.videoStatus(true,2000,1000));
    }

    @Test public void noSampleDoesNotClaimZeroUpload() {
        LiveHealth h=new LiveHealth(); h.connected(1000);
        assertEquals(-1,h.currentUpload(1000));
        assertTrue(h.summary(1000,-1,-1,LiveHealth.Microphone.UNKNOWN)
            .contains("Upload —  ·  V drops —\nMic: route unknown  ·  A drops —"));
        h.upload(2000,0);
        assertEquals(0,h.currentUpload(2000));
        assertTrue(h.summary(2000,0,0,LiveHealth.Microphone.ANDROID_DEFAULT).contains("0 b/s up"));
    }
    @Test public void freshUploadAndClockRemainMonotonic() {
        LiveHealth h=new LiveHealth(); h.connected(1000);
        h.upload(2000,3_450_000); h.upload(1999,9_000_000); h.upload(2100,-1);
        assertEquals(3_450_000,h.currentUpload(7000));
        assertEquals(-1,h.currentUpload(7001));
        assertEquals(-1,h.currentUpload(1999));
        assertEquals("00:05  ·  3.5 Mb/s up  ·  V drops 2\nMic: USB preferred  ·  A drops 1",
            h.summary(6000,2,1,LiveHealth.Microphone.USB_PREFERRED));
    }
    @Test public void reconnectClearsOldTelemetryAndDoesNotInventRouting() {
        LiveHealth h=new LiveHealth(); h.connected(1000); h.upload(2000,1000);
        h.connected(3000); h.upload(2999,9000);
        assertEquals(-1,h.currentUpload(3000));
        assertTrue(h.summary(3_703_000,0,0,LiveHealth.Microphone.PHONE_PREFERRED).startsWith("1:01:40"));
        assertEquals("Mic: phone preferred",LiveHealth.micLabel(LiveHealth.Microphone.PHONE_PREFERRED));
        assertEquals("Mic: muted",LiveHealth.micLabel(LiveHealth.Microphone.MUTED));
    }
}
