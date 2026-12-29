package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Device-only creator setup smoke; never opens the dashboard or starts a stream. */
public final class CreatorSetupDeviceTest {
    @Test public void experimentalDestinationDoesNotReuseAnotherPlatformsCredentials() {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        var prefs = inst.getTargetContext().getSharedPreferences("wired-ui", android.content.Context.MODE_PRIVATE);
        String originalPlatform = prefs.getString("platform", null);
        MainActivity a = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
            MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> ((Button)a.findViewById(R.id.show_setup)).performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<View> views = new ArrayList<>(); collect(a.getWindow().getDecorView(), views);
                Spinner platform = DestinationSelectionTestSupport.platform(a);
                assertEquals("Kick", platform.getItemAtPosition(0));
                DestinationSelectionTestSupport.choose(platform,"Kick");
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<View> views = new ArrayList<>(); collect(a.getWindow().getDecorView(), views);
                Spinner platform = DestinationSelectionTestSupport.platform(a);
                List<EditText> fields = views.stream().filter(v -> v instanceof EditText).map(v -> (EditText)v).collect(java.util.stream.Collectors.toList());
                assertEquals(2,fields.size());
                assertTrue(draftButton(a, views).isShown());
                assertTrue(draftButton(a, views).isEnabled());
                fields.get(0).setText("https://invalid.example");
                fields.get(1).setText("fake_test_value");
                DestinationSelectionTestSupport.choose(platform,"TikTok LIVE · experimental");
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<View> views = new ArrayList<>(); collect(a.getWindow().getDecorView(), views);
                assertEquals("TikTok LIVE · experimental",DestinationSelectionTestSupport.platform(a).getSelectedItem());
                assertFalse(draftButton(a, views).isShown());
                List<EditText> fields = views.stream().filter(v -> v instanceof EditText).map(v -> (EditText)v).collect(java.util.stream.Collectors.toList());
                assertNotEquals("https://invalid.example",fields.get(0).getText().toString());
                assertNotEquals("fake_test_value",fields.get(1).getText().toString());
                assertTrue(views.stream().filter(v -> v instanceof TextView).map(v -> ((TextView)v).getText().toString())
                    .anyMatch(t -> t.contains("eligible LIVE Center")));
                assertTrue(views.stream().filter(v -> v instanceof Button).map(v -> (Button)v)
                    .anyMatch(b -> b.getText().toString().equals("Go live") && !b.isEnabled()));
            });
            inst.runOnMainSync(() -> DestinationSelectionTestSupport.choose(DestinationSelectionTestSupport.platform(a),"YouTube"));
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<View> views = new ArrayList<>(); collect(a.getWindow().getDecorView(), views);
                assertTrue(views.stream().filter(v -> v instanceof TextView).map(v -> ((TextView)v).getText().toString())
                    .anyMatch(t -> t.contains("primary RTMPS URL") && t.contains("chat there")));
                List<EditText> fields = views.stream().filter(EditText.class::isInstance).map(EditText.class::cast).collect(java.util.stream.Collectors.toList());
                fields.get(0).setText("rtmps://a.rtmps.youtube.com/live2");
                fields.get(1).setText("disposable_youtube_ui_marker");
                DestinationSelectionTestSupport.choose(DestinationSelectionTestSupport.platform(a),"Twitch");
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<View> views = new ArrayList<>(); collect(a.getWindow().getDecorView(), views);
                List<EditText> fields = views.stream().filter(EditText.class::isInstance).map(EditText.class::cast).collect(java.util.stream.Collectors.toList());
                assertNotEquals("disposable_youtube_ui_marker",fields.get(1).getText().toString());
                assertTrue(views.stream().filter(v -> v instanceof TextView).map(v -> ((TextView)v).getText().toString())
                    .anyMatch(t -> t.contains("Stream Manager") && t.contains("not yet qualified")));
                assertFalse(a.findViewById(R.id.show_chat).isShown());
                assertEquals("Twitch",DestinationSelectionTestSupport.platform(a).getSelectedItem());
            });
        } finally {
            inst.runOnMainSync(a::finish);
            inst.waitForIdleSync();
            var edit = prefs.edit();
            if (originalPlatform == null) edit.remove("platform"); else edit.putString("platform", originalPlatform);
            edit.commit();
        }
    }
    private static Button draftButton(MainActivity activity, List<View> views) {
        return views.stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(b -> activity.getString(R.string.kick_draft_action).contentEquals(b.getText()))
            .findFirst().orElseThrow();
    }


    private static void collect(View view,List<View> views) {
        views.add(view);
        if (view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) collect(group.getChildAt(i),views);
    }
}
