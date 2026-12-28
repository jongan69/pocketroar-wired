package com.pocketroar.wired;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Only run on an idle, explicitly authorized debug device with the single private host receiver. */
public final class ForegroundContinuityDeviceTest {
    private static final String SERVER = "rtmp://127.0.0.1:19355/live", KEY = "wired-test";

    @Test public void homeAndActivityRecreationKeepOnePrivatePublisherUntilStop() {
        requireLab();
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Application app = (Application) inst.getTargetContext().getApplicationContext();
        Lifecycle lifecycle = new Lifecycle();
        inst.runOnMainSync(() -> app.registerActivityLifecycleCallbacks(lifecycle));
        try {
            MainActivity original = start(inst);
            prepareLab(inst, original);
            inst.runOnMainSync(() -> button(original, "Connect & start private test").performClick());
            await("private video sending before Home", 25_000, () -> visibleLive(inst, original));
            // Give the receiver pre-Home media, not just RTMP handshake.
            SystemClock.sleep(3500);
            mark(inst, "before-home");
            assertTrue(inst.getUiAutomation().performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME));
            await("actual stopped Activity and detached SurfaceView after Home", 10_000,
                () -> lifecycle.stopped.get() >= 1 && detached(inst, original));
            assertNull("No visible app Activity while on Home", lifecycle.resumed.get());
            mark(inst, "background-start");
            // The host receiver must observe file growth DURING this interval and
            // decode continuous audio and video from its one accepted connection.
            SystemClock.sleep(12_000);
            assertNull("Still backgrounded after full interval", lifecycle.resumed.get());
            mark(inst, "background-end");
            reopen(inst);
            await("same Activity visible with live preview", 12_000,
                () -> lifecycle.resumed.get() == original && visibleLive(inst, original) && attached(inst, original));
            SystemClock.sleep(3500);
            mark(inst, "resumed");
            inst.runOnMainSync(original::recreate);
            await("new Activity instance reattached to the same live feed", 15_000,
                () -> lifecycle.destroyed.get() >= 1 && lifecycle.resumed.get() != null
                    && lifecycle.resumed.get() != original && visibleLive(inst, lifecycle.resumed.get())
                    && attached(inst, lifecycle.resumed.get()));
            MainActivity recreated = lifecycle.resumed.get();
            SystemClock.sleep(3500);
            mark(inst, "recreated");
            SystemClock.sleep(3500);
            assertTrue(visibleLive(inst, recreated));
            mark(inst, "stop-requested");
            inst.runOnMainSync(() -> button(recreated, "Stop").performClick());
            await("explicit Stop leaves stopped workspace", 10_000, () -> stopped(inst, recreated));
            // No automatic restart, delayed callback or accidental second publisher.
            SystemClock.sleep(4500);
            assertTrue(stopped(inst, recreated));
            mark(inst, "explicit-stop");
        } finally {
            cleanup(inst, app, lifecycle);
        }
    }

    @Test public void unstartedPreviewDoesNotBecomeBackgroundBroadcast() {
        requireLab();
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Application app = (Application) inst.getTargetContext().getApplicationContext();
        Lifecycle lifecycle = new Lifecycle();
        inst.runOnMainSync(() -> app.registerActivityLifecycleCallbacks(lifecycle));
        try {
            MainActivity original = start(inst);
            prepareLab(inst, original);
            inst.runOnMainSync(() -> button(original, "Connect source").performClick());
            await("private preview prepared without explicit publish", 20_000,
                () -> check(inst, () -> button(original, "Go live").isEnabled()));
            assertFalse(visibleLive(inst, original));
            assertTrue(inst.getUiAutomation().performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME));
            await("preview Activity stopped", 10_000, () -> lifecycle.stopped.get() >= 1);
            SystemClock.sleep(2000);
            reopen(inst);
            await("unstarted preview canceled, not streaming", 12_000,
                () -> lifecycle.resumed.get() != null && stopped(inst, lifecycle.resumed.get()));
            assertFalse(visibleLive(inst, lifecycle.resumed.get()));
        } finally {
            cleanup(inst, app, lifecycle);
        }
    }

    private static void requireLab() {
        assumeTrue("Test must be explicitly authorized with -e foreground_home_lab true",
            "true".equals(InstrumentationRegistry.getArguments().getString("foreground_home_lab")));
        assertTrue("Private lab debug build only", BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        assertEquals("Hard-coded local test receiver only", SERVER, BuildConfig.WIRED_LAB_SERVER);
        assertEquals("Disposable fixture key only", KEY, BuildConfig.WIRED_LAB_KEY);
        var ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("Grant camera permission in normal device flow before qualification",
            android.content.pm.PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(android.Manifest.permission.CAMERA));
        assertEquals("Grant microphone permission in normal device flow before qualification",
            android.content.pm.PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO));
        if (android.os.Build.VERSION.SDK_INT >= 33) assertEquals(
            "Grant notification permission in normal device flow before background qualification",
            android.content.pm.PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS));
    }

    private static MainActivity start(Instrumentation inst) {
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(), MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return activity;
    }

    private static void reopen(Instrumentation inst) {
        inst.getTargetContext().startActivity(new Intent(inst.getTargetContext(), MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    private static void prepareLab(Instrumentation inst, MainActivity a) {
        await("private lab source controls available", 10_000, () -> check(inst, () -> platform(a).isEnabled()));
        inst.runOnMainSync(() -> {
            Button settings = a.findViewById(R.id.show_setup);
            // Combined successor has an idle Settings screen. Use its real
            // entry/exit controls, rather than starting from hidden controls.
            if (settings != null && "Settings".contentEquals(settings.getText()) && settings.isShown())
                settings.performClick();
            platform(a).setSelection(2);
            ((Spinner) a.findViewById(R.id.stream_output_orientation)).setSelection(StreamPolicy.Output.LANDSCAPE.ordinal());
            for (View v : views(a)) if (v instanceof CheckBox c) {
                if (c.getText().toString().contains("Synthetic video")) c.setChecked(true);
                if (c.getText().toString().contains("Adaptive bitrate")) c.setChecked(false);
            }
        });
        inst.waitForIdleSync();
        await("exact loopback synthetic settings confirmed", 10_000, () -> check(inst, () -> {
            List<EditText> fields = new ArrayList<>();
            boolean synthetic = false;
            for (View v : views(a)) {
                if (v instanceof EditText e) fields.add(e);
                if (v instanceof CheckBox c && c.getText().toString().contains("Synthetic video")) synthetic = c.isChecked();
            }
            return fields.size() == 2 && SERVER.contentEquals(fields.get(0).getText())
                && KEY.contentEquals(fields.get(1).getText()) && synthetic;
        }));
        inst.runOnMainSync(() -> {
            for (View v : views(a)) if (v instanceof Button b
                && "Back to home".contentEquals(b.getText()) && b.isShown()) { b.performClick(); break; }
        });
        await("actual visible synthetic private start with valid preview", 10_000,
            () -> check(inst, () -> button(a, "Connect & start private test").isEnabled()
                && button(a, "Connect & start private test").isShown() && attachedDirect(a)));
    }

    private static boolean visibleLive(Instrumentation inst, MainActivity a) {
        return a != null && check(inst, () -> {
            TextView badge = a.findViewById(R.id.monitor_state);
            return badge != null && "LAB FEED".contentEquals(badge.getText())
                && button(a, "Stop").isEnabled() && !button(a, "Go live").isEnabled();
        });
    }

    private static boolean stopped(Instrumentation inst, MainActivity a) {
        return a != null && check(inst, () -> button(a, "Connect source").isEnabled()
            && !button(a, "Go live").isEnabled() && !button(a, "Stop").isEnabled());
    }

    private static boolean attached(Instrumentation inst, MainActivity a) { return check(inst, () -> attachedDirect(a)); }
    private static boolean detached(Instrumentation inst, MainActivity a) { return check(inst, () -> !attachedDirect(a)); }
    private static boolean attachedDirect(MainActivity a) {
        SurfaceView v = a.findViewById(R.id.camera_monitor);
        return v != null && v.isAttachedToWindow() && v.getHolder().getSurface().isValid();
    }

    private static void mark(Instrumentation inst, String phase) {
        Bundle b = new Bundle();
        b.putString("home_phase", phase + "," + SystemClock.elapsedRealtime());
        inst.sendStatus(2, b);
    }
    private static boolean check(Instrumentation inst, BooleanSupplier predicate) {
        boolean[] ok = {false};
        inst.runOnMainSync(() -> ok[0] = predicate.getAsBoolean());
        return ok[0];
    }
    private static void await(String label, long millis, BooleanSupplier predicate) {
        long end = SystemClock.elapsedRealtime() + millis;
        while (SystemClock.elapsedRealtime() < end) {
            if (predicate.getAsBoolean()) return;
            SystemClock.sleep(150);
        }
        fail("Timed out: " + label);
    }
    private static void cleanup(Instrumentation inst, Application app, Lifecycle lifecycle) {
        inst.runOnMainSync(() -> {
            MainActivity a = lifecycle.resumed.get();
            if (a == null) a = lifecycle.last.get();
            if (a != null && !a.isDestroyed()) {
                Button stop = button(a, "Stop");
                if (stop.isEnabled()) stop.performClick();
                a.finish();
            }
            app.unregisterActivityLifecycleCallbacks(lifecycle);
        });
    }
    private static Spinner platform(MainActivity a) {
        return views(a).stream().filter(Spinner.class::isInstance).map(Spinner.class::cast)
            .filter(s -> s.getCount() == 4 && "Private Wi-Fi lab".equals(s.getItemAtPosition(2)))
            .findFirst().orElseThrow();
    }
    private static Button button(MainActivity a, String label) {
        return views(a).stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(b -> label.equalsIgnoreCase(b.getText().toString())).findFirst().orElseThrow();
    }
    private static List<View> views(MainActivity a) {
        List<View> result = new ArrayList<>();
        collect(a.getWindow().getDecorView(), result);
        return result;
    }
    private static void collect(View v, List<View> result) {
        result.add(v);
        if (v instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), result);
    }
    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        final AtomicReference<MainActivity> resumed = new AtomicReference<>(), last = new AtomicReference<>();
        final AtomicInteger stopped = new AtomicInteger(), destroyed = new AtomicInteger();
        public void onActivityCreated(Activity a, Bundle b) { if (a instanceof MainActivity m) last.set(m); }
        public void onActivityStarted(Activity a) {}
        public void onActivityResumed(Activity a) { if (a instanceof MainActivity m) resumed.set(m); }
        public void onActivityPaused(Activity a) { if (a instanceof MainActivity m) resumed.compareAndSet(m, null); }
        public void onActivityStopped(Activity a) { if (a instanceof MainActivity) stopped.incrementAndGet(); }
        public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        public void onActivityDestroyed(Activity a) { if (a instanceof MainActivity) destroyed.incrementAndGet(); }
    }
}
