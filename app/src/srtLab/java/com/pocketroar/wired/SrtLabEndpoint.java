package com.pocketroar.wired;

import java.util.regex.Pattern;

/** No DNS, credentials, query options, or non-private destinations for this fixture. */
final class SrtLabEndpoint {
    private static final String OCTET = "(0|[1-9][0-9]{0,2})";
    private static final Pattern IPV4 = Pattern.compile(
            OCTET + "\\." + OCTET + "\\." + OCTET + "\\." + OCTET);
    private static final int PORT = 19000;

    private SrtLabEndpoint() {}

    static String callerUrl(String host) {
        if (host == null || host.length() > 15) throw invalidHost();
        var match = IPV4.matcher(host);
        if (!match.matches()) throw invalidHost();
        int a = Integer.parseInt(match.group(1)), b = Integer.parseInt(match.group(2));
        for (int i = 1; i <= 4; i++) {
            if (Integer.parseInt(match.group(i)) > 255) throw invalidHost();
        }
        if (!(a == 127 || a == 10 || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168))) throw invalidHost();
        // RootEncoder 2.8.2 requires a non-empty path or query stream ID before opening UDP.
        return "srt://" + host + ":" + PORT + "?streamid=pocketroar-lab";
    }

    enum Failure {
        INVALID_ENDPOINT, PEER_REJECTED_HANDSHAKE, TIMEOUT, NO_PEER_RESPONSE, SOCKET_UNREACHABLE,
        IO_OR_HANDSHAKE_ERROR, PEER_SHUTDOWN, PEER_ERROR, SEND_ERROR, OTHER
    }

    // Return fixed labels only: third-party messages can contain arbitrary endpoint text.
    static Failure classify(String reason) {
        if (reason == null || reason.length() > 1024) return Failure.OTHER;
        if (reason.startsWith("Endpoint malformed")) return Failure.INVALID_ENDPOINT;
        if (reason.equals("No response from server")) return Failure.NO_PEER_RESPONSE;
        if (reason.equals("Shutdown received from server")) return Failure.PEER_SHUTDOWN;
        if (reason.startsWith("PeerError: ")) return Failure.PEER_ERROR;
        if (reason.startsWith("Error send packet")) return Failure.SEND_ERROR;
        if (reason.startsWith("Error configure stream, ")) {
            var details = reason.substring("Error configure stream, ".length())
                    .toLowerCase(java.util.Locale.ROOT);
            if (details.startsWith("reject")) return Failure.PEER_REJECTED_HANDSHAKE;
            if (details.contains("timeout") || details.contains("timed out")) return Failure.TIMEOUT;
            if (details.contains("unreachable") || details.contains("refused"))
                return Failure.SOCKET_UNREACHABLE;
            return Failure.IO_OR_HANDSHAKE_ERROR;
        }
        return Failure.OTHER;
    }

    private static IllegalArgumentException invalidHost() {
        return new IllegalArgumentException("Expected a literal RFC1918 or loopback IPv4 lab host");
    }
}
