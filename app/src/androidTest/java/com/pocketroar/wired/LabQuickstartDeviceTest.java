package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import com.pedro.library.rtmp.RtmpStream;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import java.lang.reflect.Field;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Private lab quickstart; synthetic source keeps microphone muted. */
public final class LabQuickstartDeviceTest {
    @Test public void prefillAndOnePressStartAfterFrame() { runQuickstart(false,0); }
    @Test public void adaptiveLowMotionStreamKeepsPreset() { runQuickstart(true,0); }
    @Test public void adaptiveConstrainedHighMotion() { runQuickstart(true,1); }
    @Test public void fixedConstrainedHighMotion() { runQuickstart(false,1); }
    @Test public void adaptiveConstrainedMovingScene() { runQuickstart(true,2); }
    @Test public void fixedConstrainedMovingScene() { runQuickstart(false,2); }
    private void runQuickstart(boolean useAdaptive,int fixture) {
        boolean stress=fixture!=0;
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        assertTrue(BuildConfig.WIRED_DEBUG_MODE);
        assertNotNull(LabDefaults.validated(true,BuildConfig.WIRED_LAB_SERVER,BuildConfig.WIRED_LAB_KEY));
        MainActivity a=(MainActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                for(View v:views(a))if(v instanceof Spinner s&&s.getCount()==4&&"Kick".equals(s.getItemAtPosition(0)))s.setSelection(2);
                for(View v:views(a))if(v instanceof CheckBox c) {
                    if(c.getText().toString().contains("Synthetic video")) c.setChecked(true);
                    if(c.getText().toString().contains("Adaptive bitrate")) c.setChecked(useAdaptive);
                }
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<EditText> fields=new ArrayList<>();
                for(View v:views(a))if(v instanceof EditText e)fields.add(e);
                assertEquals(2,fields.size());
                assertEquals(BuildConfig.WIRED_LAB_SERVER,fields.get(0).getText().toString());
                assertEquals(BuildConfig.WIRED_LAB_KEY,fields.get(1).getText().toString());
                button(a,"Connect & start private test").performClick();
            });
            long deadline=SystemClock.uptimeMillis()+22_000;
            boolean[] received={false};
            while(SystemClock.uptimeMillis()<deadline&&!received[0]){
                inst.runOnMainSync(() -> {
                    received[0]=views(a).stream().filter(TextView.class::isInstance)
                        .map(v->((TextView)v).getText().toString()).anyMatch(t->t.equals("Publishing to private lab."));
                });
                if(!received[0])SystemClock.sleep(200);
            }
            assertTrue("One deliberate quick-start reaches private lab publish with video",received[0]);
            if(stress) {
                RtmpStream[] session={null};
                inst.runOnMainSync(()->{
                    RtmpStream engine=(RtmpStream)field(a,"engine");
                    assertTrue(((MicrophoneSource)engine.getAudioSource()).isMuted());
                    session[0]=engine;
                    engine.changeVideoSource(new StressPatternSource(fixture==2));
                });
                long started=SystemClock.elapsedRealtime();int[] min={Integer.MAX_VALUE};int[] samples={0};
                for(int i=0;i<66;i++) {
                    SystemClock.sleep(1000);
                    inst.runOnMainSync(()->{
                        RtmpStream engine=(RtmpStream)field(a,"engine");
                        assertSame("No restart or replacement during benchmark",session[0],engine);
                        assertTrue("Publishing connection still active",engine.isStreaming());
                        assertTrue(((MicrophoneSource)engine.getAudioSource()).isMuted());
                        int target=(int)field(a,"requestedBitrate");long queue=(long)field(a,"queueBytes");
                        min[0]=Math.min(min[0],target);samples[0]++;
                        var c=engine.getStreamClient();
                        System.out.println("LAB_ABR,"+(SystemClock.elapsedRealtime()-started)+","+target+","+queue+","+c.getSentVideoFrames()+","+c.getDroppedVideoFrames()+","+c.getDroppedAudioFrames()+","+field(a,"requestedFps"));
                    });
                }
                assertEquals("All 66 one-second samples came from the same active publisher",66,samples[0]);
                if(useAdaptive)assertTrue("Constrained high-motion queue lowers target; scene adapts only if queue builds",(fixture==2 || min[0]<3_500_000) && min[0]>=AdaptiveVideoBitrate.MIN_VIDEO_BPS);
                else assertEquals(3_500_000,min[0]);
            } else SystemClock.sleep(useAdaptive ? 6000 : 1200);
            if (useAdaptive && !stress) inst.runOnMainSync(() -> assertTrue("Low-motion uncongested link keeps configured 3.5 Mb/s video target",
                views(a).stream().filter(TextView.class::isInstance).map(v->((TextView)v).getText().toString())
                    .anyMatch(t->t.contains("Target: 3500 kb/s"))));
            inst.runOnMainSync(() -> button(a,"Stop").performClick());
        }finally{inst.runOnMainSync(a::finish);}
    }
    private static Object field(MainActivity a,String name){try{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(a);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static List<View> views(MainActivity a){List<View> out=new ArrayList<>();collect(a.getWindow().getDecorView(),out);return out;}
    private static void collect(View v,List<View> out){out.add(v);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),out);}
    private static Button button(MainActivity a,String label){for(View v:views(a))if(v instanceof Button b&&b.getText().toString().equalsIgnoreCase(label))return b;throw new AssertionError(label);}
}
