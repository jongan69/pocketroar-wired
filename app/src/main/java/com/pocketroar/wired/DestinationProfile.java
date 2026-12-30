package com.pocketroar.wired;

import java.util.List;

/** Display order is not credential identity. Existing vault and preferences use Mode.name(). */
record DestinationProfile(StreamPolicy.Mode mode, String label, String dashboard, String note, String serverHint) {
    private static final DestinationProfile KICK = new DestinationProfile(StreamPolicy.Mode.KICK, "Kick",
        "https://dashboard.kick.com/channel/stream", "Copy your secure Stream URL and private key from Creator Dashboard. Set title and category there. Public Kick chat is read-only in Studio.", "Secure Kick Stream URL");
    private static final DestinationProfile YOUTUBE = new DestinationProfile(StreamPolicy.Mode.YOUTUBE, "YouTube",
        "https://www.youtube.com/live_dashboard", "In Live Control Room, select the lock next to Stream URL and copy the primary RTMPS URL and separate stream key. Manage title, visibility and chat there. Provider playback is not yet qualified.", "Primary YouTube RTMPS URL");
    private static final DestinationProfile TWITCH = new DestinationProfile(StreamPolicy.Mode.TWITCH, "Twitch",
        "https://dashboard.twitch.tv/", "Use Creator Dashboard → Settings → Stream for your private key, and the official secure ingest URL. Set title, category and chat in Stream Manager. Provider playback is not yet qualified.", "Official Twitch RTMPS URL");
    private static final DestinationProfile CUSTOM = new DestinationProfile(StreamPolicy.Mode.CUSTOM, "Custom RTMPS",
        null, "Enter an authorized secure RTMPS destination and its separate key. No integrated chat or provider verification.", "Authorized secure server URL");
    private static final DestinationProfile TIKTOK = new DestinationProfile(StreamPolicy.Mode.TIKTOK, "TikTok LIVE · experimental",
        "https://livecenter.tiktok.com/activity/obs_onboarding", "Experimental: eligible LIVE Center external encoder only. Copy the secure server URL and key for this account. Set title, topic, cover and chat there. Provider playback is not yet qualified.", "Eligible LIVE Center secure URL");
    private static final DestinationProfile LAB = new DestinationProfile(StreamPolicy.Mode.LAB, "Private Wi-Fi lab",
        null, "Debug-only receiver on your trusted Wi-Fi network. No provider account or chat.", "Private local RTMP(S) URL");

    static List<DestinationProfile> offered(boolean engineering) {
        return engineering ? List.of(KICK,YOUTUBE,TWITCH,TIKTOK,CUSTOM,LAB) : List.of(KICK,YOUTUBE,TWITCH,CUSTOM);
    }
    static int restoredIndex(List<DestinationProfile> profiles, String storedMode) {
        for (int i=0; i<profiles.size(); i++) {
            if (profiles.get(i).mode != StreamPolicy.Mode.LAB && profiles.get(i).mode.name().equals(storedMode)) return i;
        }
        return 0;
    }
    static DestinationProfile selected(List<DestinationProfile> profiles,int index) {
        if (index<0 || index>=profiles.size()) throw new IllegalArgumentException("Choose a stream destination.");
        return profiles.get(index);
    }
    static boolean hasDock(StreamPolicy.Mode mode, boolean youtubeAvailable) {
        return mode == StreamPolicy.Mode.KICK || youtubeAvailable && mode == StreamPolicy.Mode.YOUTUBE;
    }
}
