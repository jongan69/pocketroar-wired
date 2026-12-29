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
    @Test public void settingsLockedDuringPreviewAndSyntheticCannotPublishPublicly() {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        MainActivity a = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
            MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        int[] initial = {0};
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                button(a,"Settings").performClick();
                initial[0] = platform(a).getSelectedItemPosition();
                DestinationSelectionTestSupport.choose(platform(a),"Private Wi-Fi lab");
                views(a).stream().filter(v -> v instanceof CheckBox c && c.getText().toString().contains("Synthetic video"))
                    .map(v -> (CheckBox)v).findFirst().orElseThrow().setChecked(true);
                assertTrue("Idle settings own the lifecycle-bound Back callback",
                    a.getOnBackPressedDispatcher().hasEnabledCallbacks());
                a.getOnBackPressedDispatcher().onBackPressed();
                assertFalse("Home must delegate Back to Android",
                    a.getOnBackPressedDispatcher().hasEnabledCallbacks());
            });
            long homeDeadline=SystemClock.uptimeMillis()+8_000;boolean[] home={false};
            while(SystemClock.uptimeMillis()<homeDeadline&&!home[0]){
                inst.waitForIdleSync();inst.runOnMainSync(()->home[0]=button(a,"Connect source").isShown()&&button(a,"Connect source").isEnabled());
                if(!home[0])SystemClock.sleep(100);
            }
            assertTrue("Home preview available",home[0]);
            inst.runOnMainSync(() -> button(a,"Connect source").performClick());
            long until = SystemClock.uptimeMillis()+18_000;
            boolean[] ready = {false};
            while (SystemClock.uptimeMillis()<until && !ready[0]) {
                inst.runOnMainSync(() -> ready[0] = button(a,"Go live").isEnabled());
                if (!ready[0]) SystemClock.sleep(200);
            }
            assertTrue("Synthetic preview became ready",ready[0]);
            inst.runOnMainSync(() -> {
                assertFalse("Settings hidden while preview owns the camera",platform(a).isShown());
                assertFalse(button(a,"Settings locked").isEnabled());
                assertFalse("Active preview must not intercept Back as settings",
                    a.getOnBackPressedDispatcher().hasEnabledCallbacks());
                assertTrue(button(a,"Stop").isEnabled());
                assertFalse(button(a,"Connect source").isEnabled());
                assertFalse(button(a,"Choose graphic").isEnabled());
                DestinationSelectionTestSupport.choose(platform(a),"Kick");
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertFalse(button(a,"Save").isShown());
                assertFalse(button(a,"Forget").isShown());
                assertFalse(button(a,"Go live").isEnabled());
                List<EditText> fields = views(a).stream().filter(v -> v instanceof EditText)
                    .map(v -> (EditText)v).collect(java.util.stream.Collectors.toList());
                assertEquals(2,fields.size());
                assertTrue(fields.stream().noneMatch(View::isShown));
                fields.get(0).setText("rtmps://placeholder.invalid");
                fields.get(1).setText("preview_test_only");
                DestinationSelectionTestSupport.choose(platform(a),"Private Wi-Fi lab");
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertTrue(button(a,"Go live").isEnabled());
                assertFalse(button(a,"Connect source").isEnabled());
                assertTrue(button(a,"Stop").isEnabled());
                button(a,"Stop").performClick();
                assertFalse(button(a,"Stop").isEnabled());
                platform(a).setSelection(initial[0]);
            });
            inst.waitForIdleSync();
        } finally { inst.runOnMainSync(a::finish); }
    }
    private static Spinner platform(MainActivity a) {
        return DestinationSelectionTestSupport.platform(a);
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
