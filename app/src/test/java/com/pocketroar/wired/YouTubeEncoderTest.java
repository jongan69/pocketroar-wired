package com.pocketroar.wired;

import com.pedro.common.UrlParser;
import org.junit.Test;
import static org.junit.Assert.*;

public final class YouTubeEncoderTest {
    private static final StreamPolicy.Mode YOUTUBE = StreamPolicy.Mode.YOUTUBE;

    @Test public void primaryEncoderProfileUsesSecureIngestAndSeparateSyntheticName() throws Exception {
        // Parse locally. No socket, account, saved credentials or provider request.
        for (boolean debug : new boolean[]{false, true}) {
            String endpoint = StreamPolicy.endpoint(YOUTUBE,
                "rtmps://a.rtmps.youtube.com:443/live2", "synthetic-only", debug);
            UrlParser ingest = UrlParser.Companion.parse(endpoint, new String[]{"rtmps"});
            assertEquals("rtmps", ingest.getScheme());
            assertEquals("a.rtmps.youtube.com", ingest.getHost());
            assertEquals(Integer.valueOf(443), ingest.getPort());
            assertEquals("live2", ingest.getAppName());
            assertEquals("synthetic-only", ingest.getStreamName());
            assertEquals("rtmps://a.rtmps.youtube.com:443/live2", ingest.getTcUrl());
            assertNull(ingest.getQuery());
            assertNull(ingest.getAuth());
        }
    }

    @Test public void qualityChoicesMatchEncoderTargetsOnlyYouTubeChanges() {
        for (var mode : StreamPolicy.Mode.values()) {
            boolean youtube = mode == YOUTUBE;
            assertArrayEquals(new String[]{youtube ? "720p30 · 3.0 Mb/s" : "720p30 · 2.5 Mb/s",
                "720p30 · 3.5 Mb/s", "720p30 · 4.5 Mb/s"}, StreamPolicy.qualityLabels(mode));
            assertEquals(youtube ? 3_000_000 : 2_500_000, StreamPolicy.bitrate(mode, 0));
            assertEquals(3_500_000, StreamPolicy.bitrate(mode, 1));
            assertEquals(4_500_000, StreamPolicy.bitrate(mode, 2));
        }
        assertThrows(IllegalArgumentException.class, () -> StreamPolicy.bitrate(YOUTUBE, -1));
        assertThrows(IllegalArgumentException.class, () -> new PublicAdaptiveVideoBitrate(2_500_000, YOUTUBE));
    }

    @Test public void manualReliefNeverRaisesOrDropsBelowTheSelectedFloor() {
        for (var mode : StreamPolicy.Mode.values()) {
            var pressure = new NetworkPressureMonitor(mode);
            pressure.observe(0, 0, 350_000, 3_500_000, 0, 0);
            pressure.observe(2000, 2000, 350_000, 3_500_000, 0, 0);
            assertEquals(mode == YOUTUBE ? 3_000_000 : 2_600_000,
                pressure.lowerTarget(2000, 3_500_000));
            assertEquals(0, pressure.lowerTarget(2000, StreamPolicy.videoFloor(mode)));
            assertEquals(0, pressure.lowerTarget(2000, StreamPolicy.videoFloor(mode) - 1));
        }
    }

    @Test public void adaptiveReliefHonorsFloorAndCanRecoverAfterCleanTelemetry() {
        var adaptive = new PublicAdaptiveVideoBitrate(3_500_000, YOUTUBE);
        for (int t = 0; t < 3; t++)
            assertEquals(0, sample(adaptive, t, 350_000));
        assertEquals(3_000_000, sample(adaptive, 3, 350_000));
        assertEquals(3_500_000, adaptive.target());
        adaptive.applied(3000, 3_000_000);
        for (int t = 4; t <= 10; t++)
            assertEquals(0, sample(adaptive, t, 350_000));
        for (int t = 11; t < 26; t++)
            assertEquals(0, sample(adaptive, t, 0));
        assertEquals(3_300_000, sample(adaptive, 26, 0));
    }

    private static int sample(PublicAdaptiveVideoBitrate policy, int second, long queue) {
        return policy.observe(second * 1000L, second * 1000L, queue, 3_500_000, second * 30L, 0, 0);
    }
}
