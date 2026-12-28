package com.pocketroar.wired;

import java.net.URI;
import java.util.Locale;

/** Public, read-only Kick browser dock. Never accepts ingest credentials or arbitrary URLs. */
final class KickChatPolicy {
    private KickChatPolicy() {}

    static String channel(String input) {
        if (input == null || input.length() > 64) throw new IllegalArgumentException("Enter a public Kick channel handle.");
        String value = input.trim();
        if (value.startsWith("@")) value = value.substring(1);
        if (!value.matches("[a-zA-Z0-9_-]{1,25}"))
            throw new IllegalArgumentException("Enter the public Kick username, not a URL or stream key.");
        return value.toLowerCase(Locale.ROOT);
    }

    static URI dock(String input) {
        return URI.create("https://kick.com/popout/" + channel(input) + "/chat");
    }

    static boolean permitsNavigation(String url, String channel) {
        try { return dock(channel).equals(URI.create(url)); }
        catch (RuntimeException ignored) { return false; }
    }

    static boolean permitsResource(String url, String method) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            // Kick supplies its own public dock assets. No arbitrary top-level page, local
            // content, cleartext, credentials in URL or outgoing form/API POST.
            return ("GET".equals(method) || "HEAD".equals(method)) &&
                "https".equalsIgnoreCase(uri.getScheme()) && host != null &&
                host.contains(".") && host.matches("[A-Za-z0-9.-]+") && !host.matches("[0-9.]+") &&
                !host.toLowerCase(Locale.ROOT).endsWith(".local") &&
                uri.getRawUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
        } catch (RuntimeException ignored) { return false; }
    }
}
