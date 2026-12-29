package com.pocketroar.wired;

import android.accessibilityservice.AccessibilityService;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import java.util.function.BooleanSupplier;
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

    /** Idle activity only. No lab receiver, capture permissions or channel. */
    @Test public void standbySurvivesHomeResumeAndActivityRecreation() {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        var context = inst.getTargetContext();
        assertEquals("", context.getSharedPreferences("wired-ui", android.content.Context.MODE_PRIVATE)
            .getString("kickChatChannel", ""));
        var monitor = ActivityLifecycleMonitorRegistry.getInstance();
        Intent launch = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        MainActivity original = (MainActivity) inst.startActivitySync(launch);
        try {
            awaitUi(inst, "initial standby", () -> standby(original));
            assertTrue(inst.getUiAutomation().performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME));
            awaitUi(inst, "Home stops Studio and releases the preview surface", () ->
                monitor.getLifecycleStageOf(original) == Stage.STOPPED && !validSurface(original));

            context.startActivity(new Intent(launch).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            awaitUi(inst, "same idle Studio resumes", () ->
                monitor.getLifecycleStageOf(original) == Stage.RESUMED && standby(original));
            inst.runOnMainSync(original::recreate);
            awaitUi(inst, "new Studio instance returns to standby", () ->
                original.isDestroyed() && monitor.getActivitiesInStage(Stage.RESUMED).stream()
                    .anyMatch(a -> a instanceof MainActivity next && next != original && standby(next)));
        } finally {
            inst.runOnMainSync(() -> {
                if (!original.isDestroyed()) original.finish();
                for (var a : monitor.getActivitiesInStage(Stage.RESUMED))
                    if (a instanceof MainActivity && a != original) a.finish();
            });
            inst.waitForIdleSync();
        }
    }

    private static boolean validSurface(MainActivity activity) {
        SurfaceView preview = activity.findViewById(R.id.camera_monitor);
        return preview != null && preview.getHolder().getSurface().isValid();
    }

    private static boolean standby(MainActivity activity) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        TextView badge = activity.findViewById(R.id.monitor_state);
        return validSurface(activity) && "STANDBY".contentEquals(badge.getText())
            && !activity.findViewById(R.id.studio_settings).isShown()
            && findAction(content, "Connect source").isEnabled()
            && !findAction(content, "Go live").isEnabled() && !findAction(content, "Stop").isEnabled();
    }

    private static void awaitUi(Instrumentation inst, String label, BooleanSupplier condition) {
        long end = SystemClock.elapsedRealtime() + 15_000;
        boolean[] ready = {false};
        while (SystemClock.elapsedRealtime() < end) {
            inst.runOnMainSync(() -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            SystemClock.sleep(100);
        }
        fail("Timed out waiting for " + label);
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
