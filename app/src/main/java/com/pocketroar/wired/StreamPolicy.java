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
    /** Immutable per-preview/broadcast encoder format. RootEncoder takes the
     * landscape base dimensions plus rotation, swaps the actual codec size at 90/270. */
    enum Output {
        LANDSCAPE("Landscape · 1280×720", 0), PORTRAIT("Portrait · 720×1280", 90);
        final String label;
        private final int rotation;
        Output(String label, int rotation) { this.label = label; this.rotation = rotation; }
        int rotation() { return rotation; }
        boolean portrait() { return rotation == 90; }
        int width() { return portrait() ? HEIGHT : WIDTH; }
        int height() { return portrait() ? WIDTH : HEIGHT; }
        boolean acceptsBaseSource(int width, int height, int fps, int rotation) {
            return width == WIDTH && height == HEIGHT && fps == FPS && rotation == this.rotation;
        }
        String resolutionLabel() { return width() + "×" + height() + " · " + FPS + " fps"; }
    }

    enum Mode { KICK, CUSTOM, LAB, TIKTOK, YOUTUBE, TWITCH }

    private StreamPolicy() {}

    static final int DEFAULT_VIDEO_FLOOR = 800_000;

    // YouTube's 720p30 H.264 encoder settings specify a 3 Mb/s minimum.
    // https://support.google.com/youtube/answer/2853702
    static int videoFloor(Mode mode) {
        return mode == Mode.YOUTUBE ? 3_000_000 : DEFAULT_VIDEO_FLOOR;
    }

    static int bitrate(Mode mode, int preset) {
        return Math.max(videoFloor(mode), bitrate(preset));
    }

    static String[] qualityLabels(Mode mode) {
        String[] labels = new String[3];
        for (int i = 0; i < labels.length; i++)
            labels[i] = String.format(Locale.ROOT, "720p30 · %.1f Mb/s", bitrate(mode, i) / 1_000_000.0);
        return labels;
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
        if (mode == Mode.YOUTUBE || mode == Mode.TWITCH) {
            String platform = mode == Mode.YOUTUBE ? "YouTube" : "Twitch";
            if (!"rtmps".equalsIgnoreCase(scheme))
                throw new IllegalArgumentException(platform + " requires a secure rtmps:// server URL.");
            if (uri.getPort() != -1 && uri.getPort() != 443)
                throw new IllegalArgumentException(platform + " secure ingest uses port 443.");
            if (mode == Mode.YOUTUBE) {
                // Google requires the secure URL supplied by Live Control Room and port 443.
                // OBS's public primary template is /live2; backup query handling is not qualified.
                if (!h.equals("a.rtmps.youtube.com") || !("/live2".equals(path) || "/live2/".equals(path)))
                    throw new IllegalArgumentException("Copy the primary secure Stream URL from YouTube Live Control Room (lock icon), without the key.");
                return "rtmps://" + h + ":443/live2/" + keyValue;
            }
            // Twitch's documented secure default and regional templates. Host families overlap
            // Kick; this explicit mode is the user's choice, never inferred from the hostname.
            boolean twitchHost = h.equals("ingest.global-contribute.live-video.net")
                || h.matches("[a-z][a-z0-9-]{0,62}\\.contribute\\.live-video\\.net");
            if (!twitchHost || !("/app".equals(path) || "/app/".equals(path)))
                throw new IllegalArgumentException("Copy an official secure Twitch ingest server URL ending in /app, without the key.");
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
