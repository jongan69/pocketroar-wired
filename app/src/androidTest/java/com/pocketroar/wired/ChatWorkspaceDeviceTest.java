package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewParent;
import android.widget.Button;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

import static org.junit.Assert.*;

/** Clean managed-device UI smoke only. No channel, credentials, camera permission or network. */
public final class ChatWorkspaceDeviceTest {
    @Test public void chatToggleKeepsExactPreviewAndAccessibleStop() {
        assertDock("KICK","showKickChat","Kick");
    }

    @Test public void youtubeChatUsesSameStablePreviewWithoutGoogleAccess() {
        org.junit.Assume.assumeTrue(YouTubeChatDock.SUPPORTED);
        assertDock("YOUTUBE","showYouTubeChat","YouTube");
    }

    private void assertDock(String platform, String key, String label) {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Context target = inst.getTargetContext();
        var preferences = target.getSharedPreferences("wired-ui",Context.MODE_PRIVATE);
        // Never open a pre-existing public channel on someone's configured handset.
        assertEquals("",preferences.getString("kickChatChannel",""));
        assertEquals("",preferences.getString("youtubeChatVideo",""));
        String oldPlatform = preferences.getString("platform",null);
        boolean prior = preferences.getBoolean(key,false);
        boolean hadPrior = preferences.contains(key);
        preferences.edit().putString("platform",platform).putBoolean(key,true).apply();
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(target, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            SurfaceView preview = activity.findViewById(R.id.camera_monitor);
            SurfaceHolder holder = preview.getHolder();
            ViewParent parent = preview.getParent();
            Button toggle = activity.findViewById(R.id.show_chat);
            int width = preview.getWidth(),height = preview.getHeight();
            assertTrue(width > 0 && height > 0);
            assertTrue(preview.isShown());
            assertEquals("Hide "+label+" chat",toggle.getContentDescription().toString());
            inst.runOnMainSync(() -> assertTrue(toggle.performClick()));
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertSame(preview, activity.findViewById(R.id.camera_monitor));
                assertSame(holder, preview.getHolder());
                assertSame(parent, preview.getParent());
                assertTrue(preview.isShown());
                assertEquals(width,preview.getWidth());
                assertEquals(height,preview.getHeight());
                assertTrue(toggle.isShown());
                assertEquals("Show "+label+" chat",toggle.getContentDescription().toString());
                assertFalse(preferences.getBoolean(key,true));
                assertTrue(toggle.getHeight() >= Math.round(48 * activity.getResources().getDisplayMetrics().density));
                assertTrue(activity.findViewById(R.id.show_setup).isShown());
                // No channel selected means neither branch creates a WebView.
                assertFalse(hasWebView(activity.findViewById(R.id.kick_chat)));
                assertTrue(toggle.performClick());
            });
            inst.waitForIdleSync();
            assertSame(preview,activity.findViewById(R.id.camera_monitor));
            assertEquals(width,preview.getWidth());
            assertEquals(height,preview.getHeight());
        } finally {
            inst.runOnMainSync(activity::finish);
            var editor = preferences.edit().putString("platform",oldPlatform);
            if (hadPrior) editor.putBoolean(key,prior);
            else editor.remove(key);
            editor.apply();
        }
    }

    private static boolean hasWebView(View view) {
        if (view instanceof android.webkit.WebView) return true;
        if (view instanceof android.view.ViewGroup group) {
            for (int i=0;i<group.getChildCount();i++) if (hasWebView(group.getChildAt(i))) return true;
        }
        return false;
    }
}
