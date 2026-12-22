package com.pocketroar.wired;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class SrtLabEntryDeviceTest {
    @Test public void developerEntryObeysOptInAndRejectsPublicAddress() throws Exception {
        var inst = InstrumentationRegistry.getInstrumentation();
        Activity studio = openStudio(inst);
        Activity lab = null;
        try {
            if (!BuildConfig.WIRED_SRT_DEBUG || !BuildConfig.WIRED_DEBUG_MODE) {
                inst.runOnMainSync(() -> assertNull(button(studio, "Private SRT · synthetic only")));
                return;
            }
            lab = openLab(inst, studio);
            Activity opened = lab;
            inst.runOnMainSync(() -> {
                assertTrue(findText(opened, "Idle. UDP 19000."));
                enterHost(opened, "8.8.8.8");
                button(opened, "Start SRT test").performClick();
                assertTrue(findText(opened, "Expected a literal RFC1918 or loopback IPv4 lab host"));
                assertFalse(button(opened, "Stop SRT test").isEnabled());
                assertTrue(button(opened, "Start SRT test").isEnabled());
            });
        } finally {
            if (lab != null) finish(inst, lab);
            finish(inst, studio);
        }
    }

    @Test public void explicitlyStartsAndStopsFromDeveloperEntry() throws Exception {
        var inst = InstrumentationRegistry.getInstrumentation();
        String host = InstrumentationRegistry.getArguments().getString("lab_srt_host");
        assumeTrue(BuildConfig.WIRED_SRT_DEBUG && BuildConfig.WIRED_DEBUG_MODE && host != null);
        SrtLabEndpoint.callerUrl(host);
        Activity studio = openStudio(inst);
        Activity lab = null;
        try {
            lab = openLab(inst, studio);
            Activity opened = lab;
            inst.runOnMainSync(() -> {
                enterHost(opened, host);
                button(opened, "Start SRT test").performClick();
            });
            await(inst, opened, "Sending synthetic video and silent audio.", 24);
            SystemClock.sleep(10_000);
            inst.runOnMainSync(() -> button(opened, "Stop SRT test").performClick());
            await(inst, opened, "Stopped. No automatic restart.", 5);
        } finally {
            if (lab != null) finish(inst, lab);
            finish(inst, studio);
        }
    }

    private static Activity openStudio(Instrumentation inst) {
        return inst.startActivitySync(new Intent(inst.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static Activity openLab(Instrumentation inst, Activity studio) {
        var monitor = inst.addMonitor(SrtLabActivity.class.getName(), null, false);
        try {
            inst.runOnMainSync(() -> {
                Button entry = button(studio, "Private SRT · synthetic only");
                assertNotNull(entry);
                entry.performClick();
            });
            Activity lab = inst.waitForMonitorWithTimeout(monitor, 5_000);
            assertNotNull("Private SRT entry did not open", lab);
            inst.waitForIdleSync();
            return lab;
        } finally { inst.removeMonitor(monitor); }
    }

    private static void finish(Instrumentation inst, Activity activity) {
        inst.runOnMainSync(activity::finish);
    }

    private static void enterHost(Activity screen, String host) {
        for (View view : views(screen)) if (view instanceof EditText field) {
            field.setText(host);
            return;
        }
        throw new AssertionError("No SRT listener address field");
    }

    private static Button button(Activity screen, String value) {
        for (View view : views(screen)) if (view instanceof Button b
                && value.contentEquals(b.getText())) return b;
        return null;
    }

    private static boolean findText(Activity screen, String value) {
        for (View view : views(screen)) if (view instanceof TextView t
                && value.contentEquals(t.getText())) return true;
        return false;
    }

    private static void await(Instrumentation inst, Activity screen, String value, int seconds) {
        long deadline = SystemClock.uptimeMillis() + TimeUnit.SECONDS.toMillis(seconds);
        boolean[] matched = {false};
        do {
            inst.runOnMainSync(() -> matched[0] = findText(screen, value));
            if (matched[0]) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Expected SRT status: " + value);
    }

    private static List<View> views(Activity activity) {
        List<View> all = new ArrayList<>();
        collect(activity.getWindow().getDecorView(), all);
        return all;
    }

    private static void collect(View view, List<View> all) {
        all.add(view);
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            collect(group.getChildAt(i), all);
    }
}
