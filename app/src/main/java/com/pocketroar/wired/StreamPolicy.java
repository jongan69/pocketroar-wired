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
    enum Mode { KICK, CUSTOM, LAB, TIKTOK }

    private StreamPolicy() {}

    static boolean sourceAllowed(Mode mode, boolean synthetic, boolean performanceApk, boolean debug) {
        return (!synthetic && !performanceApk) || (debug && mode == Mode.LAB);
    }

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
        final URI uri;
        String input = server.trim();
        if (input.isEmpty()) throw new IllegalArgumentException("Enter the server URL from your dashboard.");
        try {
            uri = new URI(input);
        } catch (Exception ignored) {
            throw new IllegalArgumentException("The server URL format is invalid. Copy it from your dashboard.");
        }
        String host = uri.getHost();
        String scheme = uri.getScheme();
        String path = uri.getRawPath();
        if (host == null || scheme == null || uri.getUserInfo() != null || uri.getRawFragment() != null
                || uri.getRawQuery() != null || uri.getPort() > 65535 || uri.getPort() == 0)
            throw new IllegalArgumentException("The server URL format is invalid. Copy the server, not the combined stream URL.");
        String h = host.toLowerCase(Locale.ROOT);
        String keyValue = key.trim();
        if (keyValue.isEmpty()) throw new IllegalArgumentException("Enter the private stream key in the Stream key field.");
        if (!keyValue.matches("[A-Za-z0-9_.~-]{1,240}") || keyValue.equals(".") || keyValue.equals(".."))
            throw new IllegalArgumentException("The stream key format is invalid. Copy the actual key, not masked dots or a URL.");
        if (mode == Mode.KICK) {
            // Kick documents dashboard server URLs both with and without :443/app.
            // Accept only the expected secure ingest host and application path;
            // never silently send a key to a different host or concatenate it twice.
            boolean kickHost = h.endsWith(".global-contribute.live-video.net")
                || h.endsWith(".contribute.live-video.net");
            if (!"rtmps".equalsIgnoreCase(scheme))
                throw new IllegalArgumentException("Kick requires a secure rtmps:// server URL.");
            if (!kickHost)
                throw new IllegalArgumentException("This is not a recognized Kick ingest hostname. Copy the Stream URL in the Kick dashboard.");
            if (!(path == null || path.isEmpty() || path.equals("/") || path.equals("/app") || path.equals("/app/")))
                throw new IllegalArgumentException("For Kick, put only the server URL (optionally /app) in Server URL, and the key separately.");
            int port = uri.getPort();
            if (port != -1 && port != 443)
                throw new IllegalArgumentException("Kick's RTMPS ingest uses port 443.");
            return "rtmps://" + h + ":443/app/" + keyValue;
        }
        if (path == null || !path.matches("/[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*/?"))
            throw new IllegalArgumentException("The server URL needs an application path, such as /live.");
        if (mode == Mode.TIKTOK) {
            if (!debug)
                throw new IllegalArgumentException("TikTok LIVE is available only in the private engineering build.");
            if (!"rtmps".equalsIgnoreCase(scheme))
                throw new IllegalArgumentException("This TikTok test requires an official secure RTMPS server.");
            if (!(h.endsWith(".tiktok.com") || h.endsWith(".tiktokv.com") || h.endsWith(".tiktokcdn.com")))
                throw new IllegalArgumentException("Use the exact official TikTok LIVE Center server from your eligible account.");
            return uri.toASCIIString().replaceFirst("/$", "") + "/" + keyValue;
        }
        if (mode == Mode.LAB) {
            if (!debug || !privateHost(h) || !("rtmp".equalsIgnoreCase(scheme) || "rtmps".equalsIgnoreCase(scheme)))
                throw new IllegalArgumentException("The private Wi-Fi lab requires a local RTMP or RTMPS server.");
        } else if (!"rtmps".equalsIgnoreCase(scheme) || privateHost(h)) {
            throw new IllegalArgumentException("Custom public streaming requires a secure RTMPS endpoint.");
        }
        return uri.toASCIIString().replaceFirst("/$", "") + "/" + keyValue;
    }
}
