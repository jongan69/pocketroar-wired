package com.pocketroar.wired;

import java.util.Locale;

/** Local sender telemetry only: not a viewer/playback or actual microphone-route claim. */
final class LiveHealth {
    static final long MAX_UPLOAD_AGE_MS = 5_000;
    // Sampled once per second; distinguish a short missed poll from a local
    // sender stall before the existing seven-second safety watchdog stops.
    static final long MAX_VIDEO_PROGRESS_AGE_MS = 3_000;
    enum VideoStatus { WAITING, RECENT, STALE }

    static VideoStatus videoStatus(boolean everSent,long lastProgressAt,long now) {
        if (!everSent) return VideoStatus.WAITING;
        if (lastProgressAt < 0 || now < lastProgressAt ||
            now - lastProgressAt >= MAX_VIDEO_PROGRESS_AGE_MS) return VideoStatus.STALE;
        return VideoStatus.RECENT;
    }
    enum Microphone { USB_PREFERRED, PHONE_PREFERRED, ANDROID_DEFAULT, MUTED, UNKNOWN }
    private long connectedAt = -1, uploadAt = -1, uploadBps = -1;

    void connected(long now) {
        if (now < 0) throw new IllegalArgumentException("Negative monotonic time");
        connectedAt = now; uploadAt = uploadBps = -1;
    }

    void upload(long at, long bps) {
        if (connectedAt < 0 || at < connectedAt || at < uploadAt || bps < 0) return;
        uploadAt = at; uploadBps = bps;
    }

    long currentUpload(long now) {
        return uploadAt >= 0 && now >= uploadAt && now - uploadAt <= MAX_UPLOAD_AGE_MS
            ? uploadBps : -1;
    }

    String summary(long now, long videoDropped, long audioDropped, Microphone microphone) {
        long seconds = connectedAt < 0 || now < connectedAt ? 0 : (now-connectedAt)/1000;
        String duration = seconds < 3600
            ? String.format(Locale.ROOT, "%02d:%02d",seconds/60,seconds%60)
            : String.format(Locale.ROOT, "%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
        long measured = currentUpload(now);
        String upload = measured < 0 ? "Upload —"
            : measured < 1000 ? measured + " b/s up"
            : measured < 1_000_000 ? measured / 1000 + " kb/s up"
            : String.format(Locale.ROOT,"%.1f Mb/s up",measured/1_000_000.0);
        return duration + "  ·  " + upload + "  ·  V drops " + count(videoDropped)
            + "\n" + micLabel(microphone) + "  ·  A drops " + count(audioDropped);
    }

    static String micLabel(Microphone microphone) {
        return switch (microphone == null ? Microphone.UNKNOWN : microphone) {
            case USB_PREFERRED -> "Mic: USB preferred";
            case PHONE_PREFERRED -> "Mic: phone preferred";
            case ANDROID_DEFAULT -> "Mic: Android default";
            case MUTED -> "Mic: muted";
            case UNKNOWN -> "Mic: route unknown";
        };
    }

    static String count(long count) { return count < 0 ? "—" : Long.toString(count); }
}
