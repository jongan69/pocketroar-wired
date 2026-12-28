package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class KickChatPolicyTest {
    @Test public void createsOnlyThePublicDocumentedDock() {
        String url = "https://kick.com/popout/road_runners/chat";
        assertEquals(url, KickChatPolicy.dock(" @ROAD_Runners ").toString());
        assertTrue(KickChatPolicy.permitsNavigation(url,"road_runners"));
        assertFalse(KickChatPolicy.permitsNavigation(url + "?token=secret","road_runners"));
        assertFalse(KickChatPolicy.permitsNavigation(url + "#login","road_runners"));
        assertFalse(KickChatPolicy.permitsNavigation("https://kick.com/login","road_runners"));
        assertFalse(KickChatPolicy.permitsNavigation("https://kick.com.evil.invalid/popout/road_runners/chat","road_runners"));
        assertFalse(KickChatPolicy.permitsNavigation("http://kick.com/popout/road_runners/chat","road_runners"));
    }

    @Test public void rejectsCredentialsAndArbitraryUrlInputs() {
        for (String input : new String[]{ "", "@", "https://kick.com/creator", "abcd/../../login",
                "a?b", "a#b", "x%2Fy", "name with space", "a\u0000b", "a".repeat(26) }) {
            assertThrows(input, IllegalArgumentException.class, () -> KickChatPolicy.dock(input));
        }
    }

    @Test public void onlyAllowsReadOnlySecureResourceRequests() {
        assertTrue(KickChatPolicy.permitsResource("https://kick.com/script.js","GET"));
        assertTrue(KickChatPolicy.permitsResource("https://cdn.kick.com/image.png","HEAD"));
        assertFalse(KickChatPolicy.permitsResource("https://kick.com/form","POST"));
        assertFalse(KickChatPolicy.permitsResource("http://kick.com/script.js","GET"));
        assertFalse(KickChatPolicy.permitsResource("file:///sdcard/private","GET"));
        assertFalse(KickChatPolicy.permitsResource("content://provider/private","GET"));
        assertFalse(KickChatPolicy.permitsResource("https://secret@kick.com/","GET"));
        assertFalse(KickChatPolicy.permitsResource("https://localhost/","GET"));
        assertFalse(KickChatPolicy.permitsResource("https://192.168.1.1/","GET"));
        assertFalse(KickChatPolicy.permitsResource("https://router.local/","GET"));
        assertFalse(KickChatPolicy.permitsResource("https://kick.com:8443/","GET"));
    }
}
