package com.pocketroar.wired;

import java.util.LinkedHashMap;
import java.util.regex.Pattern;

/** UI-thread state. No tokens, chat history or page cursors in saved state. */
final class YouTubeChatState {
    private static final Pattern VIDEO = Pattern.compile(
        "(?:(?:https://(?:(?:www\\.|m\\.)?youtube\\.com/(?:watch\\?v=|live/)|youtu\\.be/))?([A-Za-z0-9_-]{11}))");
    private static final long FLOOR = 10_000L;
    private final KickChatLoadRecovery retries = new KickChatLoadRecovery();
    final LinkedHashMap<String,YouTubeChatApi.Event> rows = new LinkedHashMap<>();
    private int generation;
    private boolean resetCursor, refreshed;
    private long nextPoll;
    String video = "", cursor = "", chat = "";

    // Normalize a share link immediately. Never store or open the pasted URL or its parameters.
    static String videoId(String input) {
        if (input == null || input.length() > 1024) return "";
        String value = input.trim();
        if (value.startsWith("https://")) {
            int query = value.indexOf("watch?v=") >= 0 ? value.indexOf('&') : value.indexOf('?');
            if (query > 0) value = value.substring(0, query);
        }
        var match = VIDEO.matcher(value);
        return match.matches() ? match.group(1) : "";
    }

    static String savedId(String id, boolean remember) {
        return remember && id != null && id.equals(videoId(id)) ? id : "";
    }

    int reset(String id) {
        video = savedId(id, true);
        rows.clear();
        retries.reset();
        cursor = chat = "";
        resetCursor = refreshed = false;
        return ++generation;
    }

    boolean accepts(int request) { return request == generation && !video.isEmpty(); }

    long remaining(long now) { return Math.max(0, nextPoll - now); }

    long page(int request, YouTubeChatApi.Page page, long now) {
        if (!accepts(request)) return 0;
        for (var event : page.events()) {
            if (!event.removeId().isEmpty()) rows.remove(event.removeId());
            else if (!event.banId().isEmpty())
                rows.values().removeIf(row -> event.banId().equals(row.authorId()));
            else if (!event.id().isEmpty() && !event.text().isEmpty()) {
                rows.putIfAbsent(event.id(), event);
                if (rows.size() > 80) rows.remove(rows.keySet().iterator().next());
            }
        }
        cursor = page.next();
        retries.reset();
        resetCursor = refreshed = false;
        nextPoll = now + Math.max(FLOOR, page.intervalMs());
        return remaining(now);
    }

    boolean refreshOnce() {
        if (refreshed) return false;
        return refreshed = true;
    }

    long retry(String reason, long now) {
        if (reason.equals("page") && !cursor.isEmpty() && !resetCursor) {
            resetCursor = true;
            cursor = "";
            rows.clear();
            return Math.max(FLOOR,remaining(now));
        }
        if (!reason.equals("retry")) return 0;
        long delay = retries.nextDelay(KickChatLoadRecovery.Failure.TRANSIENT);
        return delay == 0 ? 0 : Math.max(delay,remaining(now));
    }

    static String explanation(String reason) {
        return switch (reason) {
            case "ended" -> "This live chat ended.";
            case "inactive" -> "No active chat yet. Check the video and retry once live.";
            case "disabled" -> "Chat is disabled for this video.";
            case "unavailable", "forbidden" -> "Check the video ID, account access and chat availability.";
            case "quota" -> "YouTube API daily quota reached. Open YouTube.";
            case "rate" -> "YouTube requested a pause. Try later.";
            case "auth" -> "Check Google Play services, account access and app registration.";
            case "canceled" -> "Google access canceled.";
            default -> "Chat unavailable. Retry or open YouTube.";
        };
    }
}
