package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.library.rtmp.RtmpStream;
import org.junit.Test;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Actual private ingest with a controlled synthetic source loss; no real camera or mic. */
public final class RecoverySlateDeviceTest {
    @Test public void slateKeepsSamePrivateStreamAliveAndCanRestoreThenStop() {
        scenario(false);
    }
    @Test public void slateTimeoutStopsWithoutStartingANewSession() {
        scenario(true);
    }
    private void scenario(boolean timeout) {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Bundle args=InstrumentationRegistry.getArguments();
        String url=args.getString("lab_server","");
        String key=args.getString("lab_key","");
        StreamPolicy.endpoint(StreamPolicy.Mode.LAB,url,key,true);
        MainActivity a = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                view(a, Spinner.class, "Kick").setSelection(2);
                for(View v : views(a)) if(v instanceof CheckBox c &&
                    c.getText().toString().contains("Synthetic video")) c.setChecked(true);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<EditText> fields=new ArrayList<>();
                for(View v:views(a)) if(v instanceof EditText e)fields.add(e);
                fields.get(0).setText(url); fields.get(1).setText(key);
                button(a,"Connect source").performClick();
            });
            await(inst,a,"READY",18_000);
            inst.runOnMainSync(() -> button(a,"Go live").performClick());
            await(inst,a,"PUBLISHING",18_000);
            SystemClock.sleep(1800);
            final RtmpStream[] stream={null};
            final long[] sent={0};
            inst.runOnMainSync(() -> {
                stream[0]=(RtmpStream)field(a,"engine");
                assertTrue(stream[0].getVideoSource() instanceof PatternSource);
                assertTrue(((MicrophoneSource)stream[0].getAudioSource()).isMuted());
                assertTrue(stream[0].isStreaming());
                sent[0]=stream[0].getStreamClient().getSentVideoFrames();
                assertTrue(sent[0]>0);
                ((PatternSource)stream[0].getVideoSource()).pauseFramesForTest();
                // Synthetic capture is never authorized to trigger real recovery itself.
                // This test explicitly calls the private state transition only on localhost/LAN.
                if(timeout)setLong(a,"recoveryHoldMs",4500);
                invoke(a,"beginRecovery",new Class[]{int.class},(int)field(a,"generation"));
                assertNotNull(field(a,"recoverySlate"));
            });
            SystemClock.sleep(2400);
            inst.runOnMainSync(() -> {
                assertSame(stream[0],field(a,"engine"));
                assertTrue(stream[0].getVideoSource() instanceof RecoverySlateSource);
                assertTrue(stream[0].isStreaming());
                assertTrue(((MicrophoneSource)stream[0].getAudioSource()).isMuted());
                assertTrue("Slate must drive encoder packets even with pattern paused",
                    stream[0].getStreamClient().getSentVideoFrames()>sent[0]+10);
            });
            if(timeout){
                await(inst,a,"STOPPED",8_000);
                inst.runOnMainSync(() -> assertNull(field(a,"engine")));
            }else{
                inst.runOnMainSync(() -> {
                    int g=(int)field(a,"generation"), epoch=(int)field(a,"cameraEpoch");
                    stream[0].changeVideoSource(new PatternSource(
                        () -> a.runOnUiThread(() -> invoke(a,"finishRecovery",new Class[]{int.class,int.class},g,epoch))));
                });
                SystemClock.sleep(1800);
                inst.runOnMainSync(() -> {
                    assertNull(field(a,"recoverySlate"));
                    assertSame(stream[0],field(a,"engine"));
                    assertTrue(stream[0].isStreaming());
                    assertTrue(((MicrophoneSource)stream[0].getAudioSource()).isMuted());
                    button(a,"Stop").performClick();
                    assertNull(field(a,"engine"));
                });
            }
        } finally { inst.runOnMainSync(a::finish); }
    }
    private static Object field(MainActivity a,String name){
        try{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(a);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static void setLong(MainActivity a,String name,long value){
        try{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);f.setLong(a,value);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static void invoke(MainActivity a,String name,Class<?>[] types,Object... args){
        try{Method m=MainActivity.class.getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(a,args);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static void await(Instrumentation inst,MainActivity a,String state,long timeout){
        long deadline=SystemClock.uptimeMillis()+timeout;String[] actual={""};
        while(SystemClock.uptimeMillis()<deadline){
            inst.runOnMainSync(() -> actual[0]=field(a,"state").toString());
            if(state.equals(actual[0]))return;
            SystemClock.sleep(200);
        }
        fail("Expected "+state+" actual "+actual[0]);
    }
    private static List<View> views(MainActivity a){List<View> all=new ArrayList<>();collect(a.getWindow().getDecorView(),all);return all;}
    private static void collect(View v,List<View> all){all.add(v);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),all);}
    private static Button button(MainActivity a,String label){for(View v:views(a))if(v instanceof Button b&&b.getText().toString().equalsIgnoreCase(label))return b;throw new AssertionError(label);}
    private static Spinner view(MainActivity a,Class<Spinner> ignored,String first){for(View v:views(a))if(v instanceof Spinner s&&first.equals(s.getItemAtPosition(0)))return s;throw new AssertionError(first);}
}
