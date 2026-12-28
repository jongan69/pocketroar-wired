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
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Context target = inst.getTargetContext();
        var preferences = target.getSharedPreferences("wired-ui",Context.MODE_PRIVATE);
        // Never open a pre-existing public channel on someone's configured handset.
        assertEquals("",preferences.getString("kickChatChannel",""));
        boolean prior = preferences.getBoolean("showKickChat",false);
        boolean hadPrior = preferences.contains("showKickChat");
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
            if (hadPrior) preferences.edit().putBoolean("showKickChat",prior).apply();
            else preferences.edit().remove("showKickChat").apply();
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
