package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SrtLabEndpointTest {
    @Test public void acceptsPrivateAndLoopbackIpsAtFixedPort() {
        for (String host : new String[]{"10.1.2.3", "172.16.0.1", "172.31.255.254",
                "192.168.0.4", "127.0.0.1"}) {
            assertEquals("srt://" + host + ":19000?streamid=pocketroar-lab", SrtLabEndpoint.callerUrl(host));
        }
    }

    @Test public void classifiesOnlyKnownLabelsWithoutEchoingPeerDetails() {
        assertEquals(SrtLabEndpoint.Failure.INVALID_ENDPOINT,
                SrtLabEndpoint.classify("Endpoint malformed, should be: srt://ip:port/streamid"));
        assertEquals(SrtLabEndpoint.Failure.TIMEOUT,
                SrtLabEndpoint.classify("Error configure stream, Read timed out"));
        assertEquals(SrtLabEndpoint.Failure.SOCKET_UNREACHABLE,
                SrtLabEndpoint.classify("Error configure stream, Port unreachable"));
        assertEquals(SrtLabEndpoint.Failure.PEER_REJECTED_HANDSHAKE,
                SrtLabEndpoint.classify("Error configure stream, REJECT_ROGUE"));
        assertEquals(SrtLabEndpoint.Failure.IO_OR_HANDSHAKE_ERROR,
                SrtLabEndpoint.classify("Error configure stream, private callback detail"));
        assertEquals(SrtLabEndpoint.Failure.OTHER, SrtLabEndpoint.classify("other private detail"));
        assertEquals(SrtLabEndpoint.Failure.OTHER, SrtLabEndpoint.classify("x".repeat(1025)));
    }

    @Test public void rejectsPublicAliasesAndSrtOverrides() {
        for (String host : new String[]{null, "", "127.1", "2130706433", "0177.0.0.1",
                "10.0.0.256", "10.0.00.1", "172.15.0.1", "172.32.0.1", "8.8.8.8",
                "0.0.0.0", "169.254.1.2", "100.64.0.1", "224.0.0.1", "localhost",
                "::1", "10.0.0.1 ", "10.0.0.1\n", "10.0.0.1:9", "10.0.0.1?streamid=k",
                "10.0.0.1/a", "10.0.0.1@8.8.8.8", "srt://10.1.2.3"}) {
            assertThrows(IllegalArgumentException.class, () -> SrtLabEndpoint.callerUrl(host));
        }
    }
}
