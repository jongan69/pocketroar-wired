package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.io.PlatformTestStorageRegistry;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Listing images only: actual release-variant view tree in an empty, disposable
 * emulator. No system screenshot, FLAG_SECURE remains enabled, no camera,
 * microphone, destination credentials or live account. No mock screen.
 */
public final class ReleaseListingImagesDeviceTest {
    @Test(timeout=45_000) public void renderFourEmptyReleaseStudioViews() throws Exception {
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        assertFalse("Release variant only",BuildConfig.DEBUG);
        assertFalse("No private debug lab",BuildConfig.WIRED_DEBUG_MODE);
        assertEquals("Test release APK must not be debuggable",0,
            inst.getTargetContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE);
        MainActivity activity=(MainActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            capture(inst,activity,"wired-listing-01-studio.png");
            inst.runOnMainSync(()->selector(activity,"Kick").setSelection(1));
            inst.waitForIdleSync();
            capture(inst,activity,"wired-listing-02-destination.png");
            inst.runOnMainSync(()->{
                Spinner quality=selector(activity,"720p30 · 2.5 Mb/s");
                quality.setSelection(2);
                selector(activity,"Overlay off").setSelection(1);
                ScrollView options=activity.findViewById(R.id.studio_settings);
                options.scrollTo(0,quality.getTop());
            });
            inst.waitForIdleSync();
            capture(inst,activity,"wired-listing-03-quality.png");
            inst.runOnMainSync(()->{
                button(activity,"Check USB connection").performClick();
                ScrollView options=activity.findViewById(R.id.studio_settings);
                options.fullScroll(View.FOCUS_DOWN);
            });
            inst.waitForIdleSync();
            capture(inst,activity,"wired-listing-04-device-check.png");
        } finally {inst.runOnMainSync(activity::finish);}
    }
    private static void capture(Instrumentation inst,MainActivity activity,String file) throws Exception {
        Bitmap[] result={null};
        inst.runOnMainSync(()->{
            assertTrue("FLAG_SECURE remains enabled",
                (activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0);
            View decor=activity.getWindow().getDecorView();
            for(View child:views(decor)) {
                if(child instanceof EditText e)assertEquals("No account or server/key entry",0,e.getText().length());
                if(child instanceof android.widget.TextView tv && tv.isShown()) {
                    String text=tv.getText().toString();
                    assertFalse("Release UI excludes engineering lab",text.contains("Private Wi-Fi lab")||text.contains("Synthetic video")||text.contains("TikTok LIVE · experimental"));
                }
            }
            int width=decor.getWidth(),height=decor.getHeight();
            assertTrue("Native 1920x1080 or 1080x1920 emulator viewport, no scaling/stretch",
                (width==1920 && height==1080)||(width==1080 && height==1920));
            Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            // Render the application's own actual laid-out view hierarchy. This
            // does not capture the system or other apps or clear FLAG_SECURE.
            decor.draw(new Canvas(bitmap));
            result[0]=bitmap;
        });
        assertNotNull(result[0]);
        try(OutputStream out=PlatformTestStorageRegistry.getInstance().openOutputFile(file)){
            assertTrue(result[0].compress(Bitmap.CompressFormat.PNG,100,out));
        }finally{result[0].recycle();}
    }
    private static Spinner selector(MainActivity activity,String first) {
        for(View child:views(activity.getWindow().getDecorView()))
            if(child instanceof Spinner s && s.getCount()>0 && first.equals(s.getItemAtPosition(0).toString()))return s;
        throw new AssertionError("Missing actual studio selector: "+first);
    }
    private static Button button(MainActivity activity,String label) {
        for(View child:views(activity.getWindow().getDecorView()))
            if(child instanceof Button b && label.equals(b.getText().toString()))return b;
        throw new AssertionError("Missing actual studio button: "+label);
    }
    private static List<View> views(View root){List<View> result=new ArrayList<>();collect(root,result);return result;}
    private static void collect(View view,List<View> result){
        result.add(view);
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)collect(group.getChildAt(i),result);
    }
}
