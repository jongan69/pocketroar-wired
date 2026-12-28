package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.library.rtmp.RtmpStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Explicitly opted-in synthetic private receiver test; exercises the normal video-only policy. */
public final class NormalAdaptivePrivateDeviceTest {
    @Test public void normalPolicyDownshiftsAndRecoversWithoutReplacingPublisher() {
        assumeTrue("Requires explicit private normal adaptive test authorization",
            "true".equals(InstrumentationRegistry.getArguments().getString("normal_abr_lab")));
        assertTrue(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE);
        assertEquals("rtmp://127.0.0.1:19355/live", BuildConfig.WIRED_LAB_SERVER);
        assertEquals("wired-test", BuildConfig.WIRED_LAB_KEY);
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        var ctx=inst.getTargetContext();
        assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED,ctx.checkSelfPermission(android.Manifest.permission.CAMERA));
        assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED,ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO));
        if(android.os.Build.VERSION.SDK_INT>=33)assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED,
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS));
        MainActivity a=(MainActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        boolean[] prior={false,false}, configured={false};
        int[] qualityPrior={1};
        try {
            await("bound idle workspace", 10_000, () -> check(inst, () -> field(a,"streamService") != null && button(a,"Settings").isEnabled()));
            inst.runOnMainSync(() -> {
                button(a,"Settings").performClick();
                for (View v : views(a)) if (v instanceof Spinner s && s.getCount()==4 && "Private Wi-Fi lab".equals(s.getItemAtPosition(2))) s.setSelection(2);
                ((Spinner)a.findViewById(R.id.stream_output_orientation)).setSelection(StreamPolicy.Output.LANDSCAPE.ordinal());
                qualityPrior[0]=((Spinner)field(a,"quality")).getSelectedItemPosition();
                ((Spinner)field(a,"quality")).setSelection(1);
                CheckBox normal=(CheckBox)field(a,"adaptive"), aggressive=(CheckBox)field(a,"labAdaptive");
                assertTrue("Normal ABR is wired, not a disabled preference", normal.isEnabled());
                prior[0]=normal.isChecked(); prior[1]=aggressive.isChecked();
                configured[0]=true;
                normal.setChecked(true); aggressive.setChecked(false);
                ((CheckBox)field(a,"pattern")).setChecked(true);
            });
            inst.waitForIdleSync();
            await("exact disposable endpoint and normal-only policy selected", 10_000, () -> check(inst, () -> {
                List<EditText> fields=new ArrayList<>();
                for(View v:views(a)) if(v instanceof EditText e) fields.add(e);
                return fields.size()==2 && BuildConfig.WIRED_LAB_SERVER.contentEquals(fields.get(0).getText())
                    && BuildConfig.WIRED_LAB_KEY.contentEquals(fields.get(1).getText())
                    && ((CheckBox)field(a,"adaptive")).isChecked() && !((CheckBox)field(a,"labAdaptive")).isChecked()
                    && ((CheckBox)field(a,"pattern")).isChecked();
            }));
            inst.runOnMainSync(() -> button(a,"Back to home").performClick());
            await("visible private preview action", 10_000, () -> check(inst, () -> button(a,"Connect source").isShown()
                && button(a,"Connect source").isEnabled()));
            inst.runOnMainSync(() -> button(a,"Connect source").performClick());
            await("synthetic preview ready, not publishing", 20_000,
                () -> check(inst, () -> button(a,"Go live").isEnabled()));
            Object[] owner={null}, audioEncoder={null}, audioSource={null}, policy={null};
            RtmpStream[] publisher={null};
            StressPatternSource scene=new StressPatternSource(true);
            long[] launch={0};
            inst.runOnMainSync(() -> {
                owner[0]=session(a);
                publisher[0]=(RtmpStream)field(owner[0],"engine");
                assertFalse("Fixture is staged before sending any media",publisher[0].isStreaming());
                assertTrue("Local preview remains active",publisher[0].isOnPreview());
                // Preparing bitmap frames after publication caused a real 770ms
                // gap in the first device run. Stage locally instead and verify
                // actual posted moving frames before the deliberate Go live action.
                publisher[0].changeVideoSource(scene);
            });
            await("moving fixture rendered before opening receiver connection", 10_000,
                () -> check(inst, () -> publisher[0].getVideoSource()==scene && !publisher[0].isStreaming()
                    && scene.presentedFrames()>=30 && button(a,"Go live").isEnabled()));
            inst.runOnMainSync(() -> button(a,"Go live").performClick());
            await("actual media sent to private receiver", 25_000, () -> check(inst, () -> {
                TextView badge=a.findViewById(R.id.monitor_state);
                return badge!=null && "LAB FEED".contentEquals(badge.getText());
            }));
            inst.runOnMainSync(() -> {
                assertSame(owner[0],session(a));
                assertSame(publisher[0],field(owner[0],"engine"));
                assertSame(scene,publisher[0].getVideoSource());
                assertTrue(publisher[0].isStreaming());
                policy[0]=normalPolicy(owner[0]);
                assertNotNull("Actual normal controller must be active",policy[0]);
                assertNull("Never run aggressive lab controller simultaneously",field(owner[0],"controller"));
                assertNull("No experimental frame cadence regulator",field(owner[0],"framePressure"));
                assertEquals(StreamPolicy.bitrate(1),field(owner[0],"configuredBitrate"));
                audioSource[0]=publisher[0].getAudioSource();
                assertTrue(audioSource[0] instanceof MicrophoneSource && ((MicrophoneSource)audioSource[0]).isMuted());
                audioEncoder[0]=method(publisher[0],"getAudioEncoder");
                assertEquals(StreamPolicy.MIC_BITS,field(audioEncoder[0],"bitRate"));
                assertEquals(StreamPolicy.MIC_HZ,field(audioEncoder[0],"sampleRate"));
                launch[0]=((Number)field(field(owner[0],"sessionDiagnostics"),"start")).longValue();
            });
            for(int i=0;i<110;i++){
                SystemClock.sleep(1000);
                inst.runOnMainSync(() -> {
                    Object current=session(a);
                    assertSame(owner[0],current);
                    assertSame("No publisher replacement",publisher[0],field(current,"engine"));
                    assertTrue("Same actual streaming connection",publisher[0].isStreaming());
                    assertSame(scene,publisher[0].getVideoSource());
                    assertSame(policy[0],normalPolicy(current));
                    assertSame(audioSource[0],publisher[0].getAudioSource());
                    assertTrue(((MicrophoneSource)audioSource[0]).isMuted());
                    assertSame(audioEncoder[0],method(publisher[0],"getAudioEncoder"));
                    assertEquals(StreamPolicy.MIC_HZ,field(audioEncoder[0],"sampleRate"));
                    assertEquals(StreamPolicy.MIC_BITS,field(audioEncoder[0],"bitRate"));
                    assertEquals(StreamPolicy.FPS,field(current,"requestedFps"));
                    var c=publisher[0].getStreamClient();
                    long now=SystemClock.elapsedRealtime();
                    long stamp=((Number)field(current,"queueStatsAt")).longValue();
                    String metric="NORMAL_ABR,"+(now-launch[0])+","+(stamp<0?-1:stamp-launch[0])+","+
                        field(current,"requestedBitrate")+","+field(current,"queueBytes")+","+field(current,"reportedBitrate")+","+
                        c.getSentVideoFrames()+","+c.getSentAudioFrames()+","+c.getDroppedVideoFrames()+","+c.getDroppedAudioFrames()+","+
                        field(current,"requestedFps")+","+field(audioEncoder[0],"bitRate");
                    Bundle b=new Bundle();b.putString("normal_abr_metric",metric);inst.sendStatus(2,b);
                });
            }
            inst.runOnMainSync(() -> button(a,"Stop").performClick());
            await("explicit Stop ends actual publisher", 10_000, () -> check(inst, () -> button(a,"Connect source").isEnabled()
                && !button(a,"Stop").isEnabled() && !publisher[0].isStreaming()));
        } finally {
            inst.runOnMainSync(() -> {
                if(button(a,"Stop").isEnabled())button(a,"Stop").performClick();
                if(configured[0]){
                    ((CheckBox)field(a,"adaptive")).setChecked(prior[0]);
                    ((CheckBox)field(a,"labAdaptive")).setChecked(prior[1]);
                    ((Spinner)field(a,"quality")).setSelection(qualityPrior[0]);
                }
                a.finish();
            });
        }
    }
    private static Object session(MainActivity a){return method(field(a,"streamService"),"session");}
    private static Object normalPolicy(Object session){
        for(Field f:session.getClass().getDeclaredFields())if(f.getType().getSimpleName().equals("PublicAdaptiveVideoBitrate"))return field(session,f.getName());
        return null;
    }
    private static Object field(Object owner,String name){
        for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{
            Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);
        }catch(NoSuchFieldException ignored){}catch(ReflectiveOperationException e){throw new AssertionError(e);}
        throw new AssertionError("Expected session/codec field unavailable: "+name);
    }
    private static Object method(Object owner,String name){
        for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{
            Method m=type.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(owner);
        }catch(NoSuchMethodException ignored){}catch(ReflectiveOperationException e){throw new AssertionError(e);}
        throw new AssertionError("Expected session/codec accessor unavailable: "+name);
    }
    private static boolean check(Instrumentation inst,BooleanSupplier test){boolean[] result={false};inst.runOnMainSync(()->result[0]=test.getAsBoolean());return result[0];}
    private static void await(String label,long ms,BooleanSupplier test){long end=SystemClock.elapsedRealtime()+ms;while(SystemClock.elapsedRealtime()<end){if(test.getAsBoolean())return;SystemClock.sleep(150);}fail("Timed out: "+label);}
    private static List<View> views(MainActivity a){List<View> out=new ArrayList<>();collect(a.getWindow().getDecorView(),out);return out;}
    private static void collect(View v,List<View> out){out.add(v);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),out);}
    private static Button button(MainActivity a,String name){for(View v:views(a))if(v instanceof Button b&&name.contentEquals(b.getText()))return b;throw new AssertionError(name);}
}
