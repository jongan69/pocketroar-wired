package com.pocketroar.wired;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Main-thread transport-only retry lease; never opens a socket or takes credentials from an event. */
final class LabReconnect {
    static final int MAX_ATTEMPTS = 3;
    static final long OUTAGE_LIMIT_MS = 15_000;
    private static final long FIRST_DELAY_MS = 1_000;
    private static final Pattern TRANSPORT_ERRNO = Pattern.compile(
        "^.{1,300}: (?:epipe \\(broken pipe\\)|econnreset \\(connection reset by peer\\)"
            + "|econnrefused \\(connection refused\\)|etimedout \\(connection timed out\\)"
            + "|enetunreach \\(network is unreachable\\)|ehostunreach \\(no route to host\\))$");

    enum Phase { INITIAL, MEDIA_WAIT, LIVE, BACKOFF, RETRY_STARTING, RETRY_CONNECTING, CLOSED }
    enum Failure { WAIT, IGNORE, STOP }
    record Plan(int attempt, long dueMs, long outageId) {}

    private final String endpoint;
    private Phase phase = Phase.INITIAL;
    private int attempts;
    private long expiresMs, outageId;
    private Plan pendingPlan;

    private LabReconnect(String endpoint) { this.endpoint = endpoint; }

    static LabReconnect create(boolean lab, StreamPolicy.Mode mode, boolean synthetic, boolean optedIn, String endpoint) {
        if (!lab || mode != StreamPolicy.Mode.LAB || !synthetic || !optedIn || endpoint == null) return null;
        // Re-validate the complete exact endpoint; the retry API is never fed a callback URL.
        try {
            URI uri = URI.create(endpoint);
            String path = uri.getRawPath();
            if (!"rtmp".equals(uri.getScheme()) || path == null) return null;
            int keyStart = path.lastIndexOf('/');
            if (keyStart <= 0) return null;
            int urlSplit = endpoint.length() - path.length() + keyStart;
            String normalized = StreamPolicy.endpoint(StreamPolicy.Mode.LAB,
                endpoint.substring(0, urlSplit), path.substring(keyStart + 1), lab);
            return endpoint.equals(normalized) ? new LabReconnect(endpoint) : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    boolean matches(String candidate) { return endpoint.equals(candidate); }
    String endpoint() { return endpoint; }
    Phase phase() { return phase; }
    Plan plan() { return pendingPlan; }
    boolean recovering() { return expiresMs != 0 && phase != Phase.CLOSED; }
    long expiresMs() { return expiresMs; }

    boolean transportStarted(String url, long now) {
        if (!matches(url) || expired(now)) return false;
        if (phase == Phase.INITIAL) return true;
        if (phase != Phase.RETRY_STARTING) return false;
        phase = Phase.RETRY_CONNECTING;
        return true;
    }

    boolean accepted(long now) {
        if (expired(now) || (phase != Phase.INITIAL && phase != Phase.RETRY_CONNECTING)) return false;
        phase = Phase.MEDIA_WAIT;
        return true;
    }

    boolean mediaSent(long now) {
        if (phase != Phase.MEDIA_WAIT || expired(now)) return false;
        phase = Phase.LIVE;
        expiresMs = 0;
        return true;
    }

    Failure failed(String sdkReason, long now) {
        if (phase == Phase.CLOSED) return Failure.IGNORE;
        if (!isTransportFailure(sdkReason) || expired(now)) return stop();
        if (phase == Phase.BACKOFF) return Failure.IGNORE; // A dead socket can report from reader and writer.
        if (phase == Phase.INITIAL || (phase == Phase.MEDIA_WAIT && !recovering())
                || phase == Phase.RETRY_STARTING || attempts >= MAX_ATTEMPTS) return stop();
        if (!recovering()) {
            expiresMs = now + OUTAGE_LIMIT_MS;
            ++outageId;
        }
        long due = now + (FIRST_DELAY_MS << attempts);
        if (due >= expiresMs) return stop();
        pendingPlan = new Plan(attempts + 1, due, outageId);
        phase = Phase.BACKOFF;
        return Failure.WAIT;
    }

    boolean begin(Plan plan, long now) {
        if (phase != Phase.BACKOFF || plan != pendingPlan || plan == null
                || expired(now) || now < plan.dueMs()) return false;
        attempts = plan.attempt();
        pendingPlan = null;
        phase = Phase.RETRY_STARTING;
        return true;
    }

    boolean expired(long now) { return expiresMs != 0 && now >= expiresMs; }

    private Failure stop() { close(); return Failure.STOP; }

    void close() {
        pendingPlan = null;
        expiresMs = 0;
        phase = Phase.CLOSED;
    }

    static boolean isTransportFailure(String reason) {
        if (reason == null || reason.length() > 400) return false;
        String normalized = reason.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("no response from server")) return true; // RootEncoder socket read loop.
        String suffix;
        if (normalized.startsWith("error send packet, "))
            suffix = normalized.substring("error send packet, ".length());
        else if (normalized.startsWith("error configure stream, "))
            suffix = normalized.substring("error configure stream, ".length());
        else return false;
        if (suffix.contains("ssl") || suffix.contains("tls") || suffix.contains("cert")
                || suffix.contains("auth") || suffix.contains("handshake") || suffix.contains("publish")) return false;
        return switch (suffix) {
            case "broken pipe", "connection reset by peer", "connection reset", "connection refused",
                "connection timed out", "socket timeout", "sockettimeoutexception", "eofexception",
                "network is unreachable", "no route to host", "socket closed" -> true;
            default -> TRANSPORT_ERRNO.matcher(suffix).matches();
        };
    }
}
