package com.pocketroar.wired;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;
import static java.nio.charset.StandardCharsets.UTF_8;

/** One foreground reader per instance. All calls except cancellation run on its serial worker. */
final class YouTubeChatApi {
    record Page(List<Event> events, String next, long intervalMs) {}
    record Event(String id, String authorId, String name, String text, String removeId, String banId) {}
    static final class Failure extends Exception {
        final String reason;
        Failure(String reason) { this.reason = reason; }
    }
    private static final String ROOT = "https://youtube.googleapis.com/youtube/v3/";
    private final String token;
    private volatile boolean canceled;
    private volatile HttpsURLConnection active;

    YouTubeChatApi(String token) { this.token = token; }

    String resolve(String videoId) throws Failure {
        if (videoId == null || !videoId.matches("[A-Za-z0-9_-]{11}")) throw new Failure("invalid");
        return parseVideo(videoId, request(ROOT + "videos?part=liveStreamingDetails,status&id=" + videoId
            + "&fields=items(id,status/madeForKids,liveStreamingDetails(activeLiveChatId,actualStartTime,actualEndTime))", false));
    }

    Page poll(String chatId, String pageToken) throws Failure {
        if (chatId == null || chatId.isEmpty() || chatId.length() > 2048
                || pageToken == null || pageToken.length() > 8192) throw new Failure("invalid");
        return parsePage(request(ROOT + "liveChat/messages?part=id,snippet,authorDetails&maxResults=200"
            + "&fields=offlineAt,nextPageToken,pollingIntervalMillis,items(id,authorDetails/displayName,"
            + "snippet(type,authorChannelId,displayMessage,hasDisplayContent,userBannedDetails/bannedUserDetails/channelId))"
            + "&liveChatId=" + encode(chatId) + (pageToken.isEmpty() ? "" : "&pageToken=" + encode(pageToken)), false));
    }

    void revoke() throws Failure { request("https://oauth2.googleapis.com/revoke", true); }

    void cancel() {
        if (canceled) return;
        canceled = true;
        HttpsURLConnection connection = active;
        if (connection != null) new Thread(connection::disconnect, "YouTubeChat-close").start();
    }

    private static String encode(String value) throws Failure {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new Failure("invalid"); }
    }

    private String request(String url, boolean revoke) throws Failure {
        if (canceled) throw new Failure("canceled");
        if (token == null || token.isEmpty() || token.length() > 8192 || !token.matches("[!-~]+"))
            throw new Failure("auth");
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Cache-Control", "no-store");
            active = c;
            if (canceled) throw new Failure("canceled");
            if (revoke) {
                byte[] form = ("token=" + encode(token)).getBytes(UTF_8);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(form.length);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (OutputStream out = c.getOutputStream()) { out.write(form); }
            } else c.setRequestProperty("Authorization", "Bearer " + token);
            int status = c.getResponseCode();
            if (canceled) throw new Failure("canceled");
            if (revoke && status == 200) return "";
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            long start = System.nanoTime();
            try (InputStream in = status == 200 ? c.getInputStream() : c.getErrorStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while (in != null && (n = in.read(buffer)) != -1) {
                    if (canceled) throw new Failure("canceled");
                    if (System.nanoTime() - start > 12_000_000_000L) throw new Failure("retry");
                    if (body.size() + n > 1_048_576) throw new Failure("invalid");
                    body.write(buffer, 0, n);
                }
            }
            String json = body.toString("UTF-8");
            if (status != 200) throw error(status, json);
            return json;
        } catch (IOException | RuntimeException e) {
            throw new Failure(canceled ? "canceled" : "retry");
        } finally {
            active = null;
            if (c != null) c.disconnect();
        }
    }

    static Failure error(int status, String json) {
        if (status == 401) return new Failure("auth");
        if (status == 429) return new Failure("rate");
        if (status == 408 || status >= 500) return new Failure("retry");
        String reason = "";
        try { reason = new JSONObject(json).getJSONObject("error").getJSONArray("errors")
                .getJSONObject(0).optString("reason"); }
        catch (JSONException ignored) {}
        return new Failure(switch (reason) {
            case "liveChatDisabled" -> "disabled";
            case "liveChatEnded" -> "ended";
            case "quotaExceeded", "dailyLimitExceeded" -> "quota";
            case "rateLimitExceeded", "userRateLimitExceeded" -> "rate";
            case "pageTokenInvalid", "invalidPageToken" -> "page";
            default -> status == 403 ? "forbidden" : status == 404 ? "unavailable" : "invalid";
        });
    }

    private static String string(JSONObject object, String field) {
        return object != null && object.opt(field) instanceof String s ? s : "";
    }

    static String parseVideo(String videoId, String json) throws Failure {
        try {
            JSONArray items = new JSONObject(json).getJSONArray("items");
            if (items.length() != 1) throw new Failure("unavailable");
            JSONObject video = items.getJSONObject(0);
            if (!string(video, "id").equals(videoId)) throw new Failure("unavailable");
            JSONObject status = video.optJSONObject("status");
            if (status != null && status.optBoolean("madeForKids")) throw new Failure("disabled");
            JSONObject live = video.optJSONObject("liveStreamingDetails");
            if (!string(live, "actualEndTime").isEmpty()) throw new Failure("ended");
            String id = string(live, "activeLiveChatId");
            if (id.trim().isEmpty()) throw new Failure(string(live, "actualStartTime").isEmpty() ? "inactive" : "disabled");
            if (id.length() > 2048) throw new Failure("invalid");
            return id;
        } catch (JSONException e) { throw new Failure("invalid"); }
    }

    private static String plain(String value, int limit) {
        int end = Math.min(value.length(), limit);
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end).replaceAll("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069]", " ").trim();
    }

    static Page parsePage(String json) throws Failure {
        try {
            JSONObject data = new JSONObject(json);
            if (!string(data, "offlineAt").isEmpty()) throw new Failure("ended");
            String next = string(data, "nextPageToken");
            long interval = data.optLong("pollingIntervalMillis", -1);
            if (next.trim().isEmpty() || next.length() > 8192 || interval <= 0 || interval > 4_294_967_295L)
                throw new Failure("invalid");
            JSONArray items = data.getJSONArray("items");
            if (items.length() > 200) throw new Failure("invalid");
            List<Event> events = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i), s = item.getJSONObject("snippet");
                String id = string(item, "id"), type = string(s, "type");
                if (id.isEmpty() || id.length() > 2048) continue;
                if ("tombstone".equals(type)) events.add(new Event(id, "", "", "", id, ""));
                else if ("userBannedEvent".equals(type)) {
                    String target = string(s.getJSONObject("userBannedDetails").getJSONObject("bannedUserDetails"), "channelId");
                    if (!target.isEmpty()) events.add(new Event(id, "", "", "", "", target));
                } else if (s.optBoolean("hasDisplayContent")) {
                    String text = plain(string(s, "displayMessage"), 512);
                    String name = plain(string(item.optJSONObject("authorDetails"), "displayName"), 100);
                    if (!text.isEmpty()) events.add(new Event(id, string(s, "authorChannelId"), name, text, "", ""));
                }
            }
            return new Page(Collections.unmodifiableList(events), next, interval);
        } catch (JSONException e) { throw new Failure("invalid"); }
    }
}
