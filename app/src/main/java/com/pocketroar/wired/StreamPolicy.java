package com.pocketroar.wired;

import java.net.URI;
import java.util.Locale;

final class StreamPolicy {
    static final int WIDTH = 1280;
    static final int HEIGHT = 720;
    static final int FPS = 30;
    static final int KEYFRAME_SECONDS = 2;
    static final int MIC_HZ = 48000;
    static final int MIC_BITS = 128000;
    enum Mode { KICK, CUSTOM, LAB }

    private StreamPolicy() {}

    static int bitrate(int preset) {
        return switch (preset) {
            case 0 -> 2_500_000;
            case 1 -> 3_500_000;
            case 2 -> 4_500_000;
            default -> throw new IllegalArgumentException("Choose a 720p30 quality setting.");
        };
    }

    static boolean privateHost(String host) {
        if ("localhost".equalsIgnoreCase(host)) return true;
        String[] a = host.split("\\.", -1);
        if (a.length != 4) return false;
        try {
            int[] ip = new int[4];
            for (int i = 0; i < 4; ++i) {
                if (!a[i].matches("0|[1-9][0-9]{0,2}")) return false;
                ip[i] = Integer.parseInt(a[i]);
                if (ip[i] > 255) return false;
            }
            return ip[0] == 127 || ip[0] == 10 || (ip[0] == 192 && ip[1] == 168)
                || (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31);
        } catch (RuntimeException ignored) { return false; }
    }

    static String endpoint(Mode mode, String server, String key, boolean debug) {
        try {
            URI uri = new URI(server.trim());
            String host = uri.getHost();
            String scheme = uri.getScheme();
            if (host == null || scheme == null || uri.getUserInfo() != null || uri.getRawFragment() != null
                    || uri.getRawQuery() != null || uri.getPort() > 65535 || uri.getPort() == 0
                    || !uri.getRawPath().matches("/[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*/?"))
                throw new IllegalArgumentException();
            String h = host.toLowerCase(Locale.ROOT);
            if (mode == Mode.LAB) {
                if (!debug || !privateHost(h) || !("rtmp".equalsIgnoreCase(scheme) || "rtmps".equalsIgnoreCase(scheme)))
                    throw new IllegalArgumentException();
            } else {
                if (!"rtmps".equalsIgnoreCase(scheme) || privateHost(h)) throw new IllegalArgumentException();
                boolean kickHost = h.equals("kick.com") || h.endsWith(".kick.com")
                    || h.endsWith(".global-contribute.live-video.net")
                    || h.endsWith(".contribute.live-video.net");
                if (mode == Mode.KICK && !kickHost) throw new IllegalArgumentException();
            }
            String k = key.trim();
            if (!k.matches("[A-Za-z0-9_.~-]{1,240}") || k.equals(".") || k.equals(".."))
                throw new IllegalArgumentException();
            return uri.toASCIIString().replaceFirst("/$", "") + "/" + k;
        } catch (Exception ignored) {
            // Never include the endpoint or user-supplied credentials in error messages.
            throw new IllegalArgumentException(mode == Mode.LAB
                ? "Use a private IPv4 RTMP server URL ending in /app and a separate test key."
                : "Use the RTMPS server URL from your dashboard and put the stream key in its own field.");
        }
    }
}
