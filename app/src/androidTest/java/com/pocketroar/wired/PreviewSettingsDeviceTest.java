package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Real preview lifecycle; never starts a stream or saves test credentials. */
public final class PreviewSettingsDeviceTest {
    @Test public void destinationCanChangeDuringPreviewButSyntheticCannotPublishPublicly() {
        org.junit.Assume.assumeFalse(BuildConfig.DIRECT_UVC_AVAILABLE);
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        MainActivity a = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
            MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        int[] initial = {0};
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                initial[0] = platform(a).getSelectedItemPosition();
                platform(a).setSelection(2);
                view(a,CheckBox.class).setChecked(true);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> button(a,"Connect source").performClick());
            long until = SystemClock.uptimeMillis()+18_000;
            boolean[] ready = {false};
            while (SystemClock.uptimeMillis()<until && !ready[0]) {
                inst.runOnMainSync(() -> ready[0] = button(a,"Go live").isEnabled());
                if (!ready[0]) SystemClock.sleep(200);
            }
            assertTrue("Synthetic preview became ready",ready[0]);
            inst.runOnMainSync(() -> {
                assertTrue(platform(a).isEnabled());
                assertTrue(button(a,"Stop").isEnabled());
                assertFalse(button(a,"Connect source").isEnabled());
                assertFalse(button(a,"Choose graphic").isEnabled());
                platform(a).setSelection(0);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertTrue(button(a,"Save").isEnabled());
                assertTrue(button(a,"Forget").isEnabled());
                assertFalse(button(a,"Go live").isEnabled());
                List<EditText> fields = views(a).stream().filter(v -> v instanceof EditText)
                    .map(v -> (EditText)v).collect(java.util.stream.Collectors.toList());
                assertEquals(2,fields.size());
                assertTrue(fields.stream().allMatch(View::isEnabled));
                fields.get(0).setText("rtmps://placeholder.invalid");
                fields.get(1).setText("preview_test_only");
                platform(a).setSelection(2);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertTrue(button(a,"Go live").isEnabled());
                assertFalse(button(a,"Connect source").isEnabled());
                assertTrue(button(a,"Stop").isEnabled());
                button(a,"Stop").performClick();
                assertTrue(button(a,"Connect source").isEnabled());
                platform(a).setSelection(initial[0]);
            });
            inst.waitForIdleSync();
        } finally { inst.runOnMainSync(a::finish); }
    }
    private static Spinner platform(MainActivity a) {
        return views(a).stream().filter(v -> v instanceof Spinner).map(v -> (Spinner)v)
            .filter(s -> s.getCount()==4 && "Kick".equals(s.getItemAtPosition(0))).findFirst().orElseThrow();
    }
    private static Button button(MainActivity a,String label) {
        return views(a).stream().filter(v -> v instanceof Button).map(v -> (Button)v)
            .filter(b -> label.equalsIgnoreCase(b.getText().toString())).findFirst().orElseThrow();
    }
    private static <T extends View> T view(MainActivity a,Class<T> type) {
        return views(a).stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }
    private static List<View> views(MainActivity a) {
        List<View> result = new ArrayList<>(); collect(a.getWindow().getDecorView(),result); return result;
    }
    private static void collect(View v,List<View> result) {
        result.add(v);
        if (v instanceof ViewGroup group)
            for(int i=0;i<group.getChildCount();i++) collect(group.getChildAt(i),result);
    }
}
