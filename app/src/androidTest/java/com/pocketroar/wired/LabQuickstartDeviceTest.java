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
    @Test public void adaptiveVariableLinkEndurance() { runQuickstart(true,2,210,false); }
    @Test public void privateIngestDisconnectStops() { runQuickstart(true,2,0,true); }
    private void runQuickstart(boolean useAdaptive,int fixture) { runQuickstart(useAdaptive,fixture,66,false); }
    private void runQuickstart(boolean useAdaptive,int fixture,int duration,boolean outage) {
        boolean stress=fixture!=0;
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        assertTrue(BuildConfig.WIRED_DEBUG_MODE);
        if(android.os.Build.VERSION.SDK_INT>=33) inst.getUiAutomation().grantRuntimePermission(inst.getTargetContext().getPackageName(),android.Manifest.permission.POST_NOTIFICATIONS);
        assertNotNull(LabDefaults.validated(true,BuildConfig.WIRED_LAB_SERVER,BuildConfig.WIRED_LAB_KEY));
        if ("true".equals(InstrumentationRegistry.getArguments().getString("lab_loopback_required"))) {
            assertTrue("Host harness requires disposable loopback server",
                "rtmp://127.0.0.1:19355/live".equals(BuildConfig.WIRED_LAB_SERVER));
            assertTrue("Host harness requires disposable fixture key", "wired-test".equals(BuildConfig.WIRED_LAB_KEY));
        }
        MainActivity a=(MainActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                button(a,"Settings").performClick();
                for(View v:views(a))if(v instanceof Spinner s&&s.getCount()==4&&"Kick".equals(s.getItemAtPosition(0)))s.setSelection(2);
                for(View v:views(a))if(v instanceof CheckBox c) {
                    if(c.getText().toString().contains("Synthetic video")) c.setChecked(true);
                    if(c.getText().toString().startsWith("Adaptive video bitrate")) c.setChecked(false);
                    if(c.getText().toString().contains("Adaptive bitrate and cadence")) c.setChecked(useAdaptive);
                }
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                List<EditText> fields=new ArrayList<>();
                for(View v:views(a))if(v instanceof EditText e)fields.add(e);
                assertEquals(2,fields.size());
                assertTrue("Private fixture server was not selected", BuildConfig.WIRED_LAB_SERVER.equals(fields.get(0).getText().toString()));
                assertTrue("Private fixture key was not selected", BuildConfig.WIRED_LAB_KEY.equals(fields.get(1).getText().toString()));
                button(a,"Back to home").performClick();
            });
            long visibleUntil=SystemClock.uptimeMillis()+8_000;boolean[] quickReady={false};
            while(SystemClock.uptimeMillis()<visibleUntil&&!quickReady[0]){
                inst.waitForIdleSync();inst.runOnMainSync(()->quickReady[0]=button(a,"Connect & start private test").isShown() && button(a,"Connect & start private test").isEnabled());
                if(!quickReady[0])SystemClock.sleep(100);
            }
            assertTrue("Private fixture can start from Home",quickReady[0]);
            inst.runOnMainSync(()->button(a,"Connect & start private test").performClick());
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
                if(outage) {
                    long timeout=SystemClock.elapsedRealtime()+35_000;
                    boolean[] stopped={false};
                    while(SystemClock.elapsedRealtime()<timeout&&!stopped[0]){
                        SystemClock.sleep(500);
                        inst.runOnMainSync(()->stopped[0]=field(a,"engine")==null && field(a,"state").toString().equals("STOPPED"));
                    }
                    assertTrue("Ingest failure must stop without reconnect",stopped[0]);
                    SystemClock.sleep(8000);
                    inst.runOnMainSync(()->{
                        assertNull(field(a,"engine"));
                        assertEquals("STOPPED",field(a,"state").toString());
                    });
                    return;
                }
                long started=SystemClock.elapsedRealtime();int[] min={Integer.MAX_VALUE};int[] samples={0};
                for(int i=0;i<duration;i++) {
                    SystemClock.sleep(1000);
                    final int sample=i;
                    inst.runOnMainSync(()->{
                        RtmpStream engine=(RtmpStream)field(a,"engine");
                        assertSame("No restart or replacement during benchmark",session[0],engine);
                        assertTrue("Publishing connection still active",engine.isStreaming());
                        assertTrue(((MicrophoneSource)engine.getAudioSource()).isMuted());
                        int target=(int)field(a,"requestedBitrate");long queue=(long)field(a,"queueBytes");
                        min[0]=Math.min(min[0],target);samples[0]++;
                        var c=engine.getStreamClient();
                        if(sample%30==0 && android.os.Build.VERSION.SDK_INT>=29) {
                            android.os.PowerManager pm=a.getSystemService(android.os.PowerManager.class);
                            System.out.println("LAB_THERMAL,"+sample+","+pm.getCurrentThermalStatus());
                        }
                        String metric = "LAB_ABR,"+(SystemClock.elapsedRealtime()-started)+","+target+","+queue+","+c.getSentVideoFrames()+","+c.getDroppedVideoFrames()+","+c.getDroppedAudioFrames()+","+field(a,"requestedFps");
                        System.out.println(metric);
                        android.os.Bundle status = new android.os.Bundle();
                        status.putString("lab_metric", metric);
                        inst.sendStatus(2, status);
                    });
                }
                assertEquals("All one-second samples came from the same active publisher",duration,samples[0]);
                if(useAdaptive)assertTrue("Constrained high-motion queue lowers target; scene adapts only if queue builds",(fixture==2 || min[0]<3_500_000) && min[0]>=AdaptiveVideoBitrate.MIN_VIDEO_BPS);
                else assertEquals(3_500_000,min[0]);
            } else SystemClock.sleep(useAdaptive ? 6000 : 1200);
            if (useAdaptive && !stress) inst.runOnMainSync(() -> assertTrue("Low-motion uncongested link keeps configured 3.5 Mb/s video target",
                views(a).stream().filter(TextView.class::isInstance).map(v->((TextView)v).getText().toString())
                    .anyMatch(t->t.contains("Target: 3500 kb/s"))));
            inst.runOnMainSync(() -> {
                button(a,"Stop").performClick();
                if (useAdaptive && !stress) {
                    SessionDiagnostics report = (SessionDiagnostics) field(a,"sessionDiagnostics");
                    assertNotNull(report);
                    String description = report.describe(SystemClock.elapsedRealtime());
                    assertTrue("Stopped local attempt retains actual video packet counts",
                        description.matches("(?s).*Video packets: [1-9][0-9]* sent / [0-9]+ dropped.*"));
                    assertTrue("Stopped local attempt retains actual audio packet counts",
                        description.matches("(?s).*Audio packets: [1-9][0-9]* sent / [0-9]+ dropped.*"));
                    assertTrue(description.startsWith("Last attempt"));
                    assertFalse(description.contains(BuildConfig.WIRED_LAB_SERVER));
                    assertFalse(description.contains(BuildConfig.WIRED_LAB_KEY));
                }
            });
        }finally{inst.runOnMainSync(a::finish);}
    }
    private static Object field(MainActivity a,String name){try{Field f=MainActivity.class.getDeclaredField("streamService");f.setAccessible(true);StreamForegroundService service=(StreamForegroundService)f.get(a);assertNotNull(service);Field state=StreamSession.class.getDeclaredField(name);state.setAccessible(true);return state.get(service.session());}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static List<View> views(MainActivity a){List<View> out=new ArrayList<>();collect(a.getWindow().getDecorView(),out);return out;}
    private static void collect(View v,List<View> out){out.add(v);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),out);}
    private static Button button(MainActivity a,String label){for(View v:views(a))if(v instanceof Button b&&b.getText().toString().equalsIgnoreCase(label))return b;throw new AssertionError(label);}
}
