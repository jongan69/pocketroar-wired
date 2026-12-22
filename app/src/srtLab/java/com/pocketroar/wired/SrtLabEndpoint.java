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
        return "srt://" + host + ":" + PORT;
    }

    private static IllegalArgumentException invalidHost() {
        return new IllegalArgumentException("Expected a literal RFC1918 or loopback IPv4 lab host");
    }
}
