package com.pocketroar.wired;

import org.junit.Test;

import static com.pocketroar.wired.DeviceReadiness.*;
import static org.junit.Assert.*;

public class SessionDiagnosticsTest {
    @Test public void unknownAndInvalidSamplesAreNotZeros() {
        var s = new SessionDiagnostics(1000, 0, 0);
        s.packets(-1, -1, -1, -1);
        s.throughput(-1);
        s.queue(-1);
        s.device(null);
        String report = s.describe(500);
        assertTrue(report.contains("0:00:00"));
        assertTrue(report.contains("Video packets: — sent / — dropped"));
        assertTrue(report.contains("Measured upload: — last / — peak"));
        assertTrue(report.contains("Peak queue: —"));
        s.packets(0, 0, 0, 0);
        assertTrue(s.describe(1000).contains("Video packets: 0 sent / 0 dropped"));
    }

    @Test public void countersRollAcrossResetsAndMissingSamples() {
        var s = new SessionDiagnostics(0, 3000000, 30);
        s.packets(50, 100, 8, 2);
        s.packets(58, 120, 9, 3);
        s.packets(-1, -1, -1, -1);
        s.packets(3, 130, 1, 4);
        s.packets(8, 140, 3, 4);
        assertTrue(s.describe(0).contains("66 sent / 12 dropped"));
        assertTrue(s.describe(0).contains("140 sent / 4 dropped"));
    }

    @Test public void explicitTransportBoundaryCountsEvenWhenNewPacketsExceedThePreviousSample() {
        var s = new SessionDiagnostics(1_000, 3_500_000, 30);
        s.packets(20, 31, 0, 2);
        s.queue(8_192);
        s.throughput(1_500_000);
        s.transportRestarted();
        s.transportRestarted(); // An epoch with no reported packets does not contribute.
        assertTrue(s.describe(5_000).contains("Video packets: 20 sent / 0 dropped"));
        s.packets(28, 42, 0, 3);
        s.packets(33, 47, 1, 4);
        s.finish(7_000);
        s.transportRestarted();
        s.packets(64, 66, 5, 5);
        String report = s.describe(25_000);
        assertTrue(report.contains("Last attempt • 0:00:06"));
        assertTrue(report.contains("Video packets: 53 sent / 1 dropped"));
        assertTrue(report.contains("Audio packets: 78 sent / 6 dropped"));
        assertTrue(report.contains("Peak queue: 8 KiB"));
        assertTrue(report.contains("1500 kb/s last / 1500 kb/s peak"));
    }

    @Test public void rollingSummaryKeepsFixedStorageAndCountsManySamples() {
        var s = new SessionDiagnostics(0, 3000000, 30);
        for (int i = 1; i <= 100000; i++) {
            s.packets(i, 2L * i, 0, 0);
            s.throughput(i * 1000L);
            s.queue(i * 1024L);
            s.device(new Snapshot(i % 2 == 0 ? Link.WIFI : Link.MOBILE, Internet.VALIDATED,
                100, Charging.ON_BATTERY, false, Heat.NORMAL));
        }
        String report = s.describe(24001);
        assertTrue(report.length() < 1000);
        assertTrue(report.contains("100000 sent / 0 dropped"));
        assertTrue(report.contains("Peak queue: 100000 KiB"));
        assertTrue(report.contains("99999 link changes"));
    }

    @Test public void privacyIsAnAllowlistOfCoarseValuesAndUnknownDoesNotInventChanges() {
        var s = new SessionDiagnostics(8, 1000000, 30);
        s.device(new Snapshot(Link.WIFI, Internet.VALIDATED, 91, Charging.EXTERNAL_POWER, false, Heat.WARM));
        s.device(new Snapshot(Link.UNKNOWN, Internet.UNKNOWN, -1, Charging.UNKNOWN, false, Heat.UNKNOWN));
        s.device(new Snapshot(Link.WIFI, Internet.UNVERIFIED, 87, Charging.ON_BATTERY, true, Heat.HOT));
        String report = s.describe(2500);
        assertTrue(report.contains("Wi-Fi • 0 link changes"));
        assertTrue(report.contains("unverified • 1 changes"));
        assertTrue(report.contains("hot • 1 changes"));
        assertTrue(report.contains("91% → 87%"));
        assertTrue(report.contains("on battery • 1 changes"));
        assertTrue(report.contains("on • 1 changes"));
        assertFalse(report.contains("://"));
        assertFalse(report.contains("@"));
        assertFalse(report.matches("(?s).*\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b.*"));
    }

    @Test public void finishedSummaryIsFrozenAndNewAttemptStartsClean() {
        var s = new SessionDiagnostics(1000, 1000000, 30);
        s.request(750000, 24);
        s.throughput(2000000);
        s.throughput(800000);
        s.queue(8192);
        s.queue(1024);
        s.packets(Long.MAX_VALUE, Long.MAX_VALUE, 0, 0);
        s.packets(10, 10, 0, 0);
        s.finish(7500);
        String report = s.describe(9000);
        assertTrue(report.contains("Last attempt • 0:00:06"));
        assertTrue(report.contains("750 kb/s • 24 fps cap"));
        assertTrue(report.contains("800 kb/s last / 2000 kb/s peak"));
        assertTrue(report.contains("Peak queue: 8 KiB"));
        assertTrue(report.contains(Long.toString(Long.MAX_VALUE)));
        s.packets(5, 6, 7, 8);
        s.throughput(7777);
        s.queue(9099999);
        s.request(9, 9);
        s.finish(300000);
        assertEquals(report, s.describe(350000));
        assertTrue(new SessionDiagnostics(9100, 1000000, 30).describe(9200).contains("— sent / — dropped"));
    }
}
