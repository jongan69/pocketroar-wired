package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

/** Presentation-only entry-point smoke. Never interacts with camera, microphone or network. */
public final class StudioWorkspaceDeviceTest {
    @Test public void showsStandbyAndAccessibleActionsWithoutOpeningAnySource() {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
            MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                TextView badge = activity.findViewById(R.id.monitor_state);
                SurfaceView preview = activity.findViewById(R.id.camera_monitor);
                ScrollView settings = activity.findViewById(R.id.studio_settings);
                assertEquals("STANDBY", badge.getText().toString());
                assertTrue(preview.isShown());
                assertFalse("Home does not expose settings or credentials",settings.isShown());
                assertTrue(preview.getWidth() > 0 && preview.getHeight() > 0);
                assertEquals(16.0 / 9, (double) preview.getWidth() / preview.getHeight(), .04);
                ViewGroup content = activity.findViewById(android.R.id.content);
                assertAction(content, "Connect source", true, activity);
                assertAction(content, "Go live", false, activity);
                assertAction(content, "Stop", false, activity);
                assertAction(content, "Settings", true, activity);
                assertTrue(findAction(content,"Settings").performClick());
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                SurfaceView preview = activity.findViewById(R.id.camera_monitor);
                ScrollView settings = activity.findViewById(R.id.studio_settings);
                ViewGroup content = activity.findViewById(android.R.id.content);
                assertFalse(preview.isShown());
                assertTrue(settings.isShown());
                assertAction(content,"Back to home",true,activity);
                assertTrue(findAction(content,"Session diagnostics").isShown());
                assertTrue(findAction(content,"Back to home").performClick());
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertTrue(activity.findViewById(R.id.camera_monitor).isShown());
                assertFalse(activity.findViewById(R.id.studio_settings).isShown());
                TextView badge = activity.findViewById(R.id.monitor_state);
                assertEquals("STANDBY",badge.getText().toString());
            });
        } finally {
            inst.runOnMainSync(activity::finish);
        }
    }

    private static void assertAction(ViewGroup parent, String label, boolean enabled, MainActivity activity) {
        Button action = findAction(parent, label);
        assertNotNull(label, action);
        assertTrue(action.isShown());
        assertEquals(enabled, action.isEnabled());
        assertTrue("48dp minimum", action.getHeight() >= Math.round(48 *
            activity.getResources().getDisplayMetrics().density));
    }

    private static Button findAction(View view, String label) {
        if (view instanceof Button button && label.contentEquals(button.getText())) return button;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            Button result = findAction(group.getChildAt(i), label);
            if (result != null) return result;
        }
        return null;
    }
}
