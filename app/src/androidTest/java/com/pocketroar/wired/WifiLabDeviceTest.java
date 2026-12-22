package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public final class WifiLabDeviceTest {
    @Test public void syntheticSourcePublishesAndStopsInPrivateWifiLab() {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Bundle args = InstrumentationRegistry.getArguments();
        String url = args.getString("lab_server","");
        String k = args.getString("lab_key","");
        StreamPolicy.endpoint(StreamPolicy.Mode.LAB,url,k,true);
        Intent i = new Intent(inst.getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        MainActivity a = (MainActivity) inst.startActivitySync(i);
        try {
            SystemClock.sleep(800);
            inst.runOnMainSync(() -> {
                List<View> all = new ArrayList<>();
                collect(a.getWindow().getDecorView(), all);
                for (View v : all) {
                    if (v instanceof Spinner s && s.getCount()>=3 &&
                        "Private Wi-Fi lab".equals(s.getItemAtPosition(2))) s.setSelection(2);
                    if (v instanceof CheckBox box) box.setChecked(true);
                }
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<View> all = new ArrayList<>();
                collect(a.getWindow().getDecorView(), all);
                List<EditText> fields = new ArrayList<>();
                for (View v : all) if (v instanceof EditText field) fields.add(field);
                assertEquals(2,fields.size());
                fields.get(0).setText(url); fields.get(1).setText(k);
                button(a,"Connect source").performClick();
            });
            await(inst,a,"Synthetic source ready",18_000);
            inst.runOnMainSync(() -> button(a,"Go live").performClick());
            await(inst,a,"Publishing to private lab",18_000);
            SystemClock.sleep(8000);
            inst.runOnMainSync(() -> button(a,"Stop").performClick());
            await(inst,a,"Stopped. No automatic restart.",3000);
        } finally { inst.runOnMainSync(a::finish); }
    }
    private static void collect(View v,List<View> all) {
        all.add(v);
        if(v instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) collect(group.getChildAt(i),all);
    }
    private static Button button(MainActivity a,String text) {
        List<View> all = new ArrayList<>(); collect(a.getWindow().getDecorView(), all);
        for(View v:all) if(v instanceof Button b && b.getText().toString().equalsIgnoreCase(text)) return b;
        throw new AssertionError("Button not found: "+text);
    }
    private static void await(Instrumentation inst,MainActivity a,String message,long duration) {
        long deadline = SystemClock.uptimeMillis()+duration;
        String[] headline = {""};
        while(SystemClock.uptimeMillis()<deadline) {
            inst.runOnMainSync(() -> {
                List<View> all = new ArrayList<>(); collect(a.getWindow().getDecorView(),all);
                for(View v:all) if(v instanceof TextView t && t.getText().toString().contains(message)) { headline[0]=t.getText().toString(); break; }
            });
            if(headline[0].contains(message)) return;
            SystemClock.sleep(300);
        }
        fail("Expected " + message + "; actual " + headline[0]);
    }
}
