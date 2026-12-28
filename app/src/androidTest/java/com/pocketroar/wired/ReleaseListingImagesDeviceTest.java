package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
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
        assertEquals("Exact Play launcher label", "PocketRoar Wired",
            inst.getTargetContext().getApplicationInfo().loadLabel(inst.getTargetContext().getPackageManager()).toString());
        assertEquals("Test release APK must not be debuggable",0,
            inst.getTargetContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE);
        MainActivity activity=(MainActivity)inst.startActivitySync(new Intent(inst.getTargetContext(),MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            capture(inst,activity,"wired-listing-01-studio.png");
            inst.runOnMainSync(()->((Button)activity.findViewById(R.id.show_setup)).performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(()->DestinationSelectionTestSupport.choose(DestinationSelectionTestSupport.platform(activity),"Custom RTMPS"));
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
            inst.runOnMainSync(()->activity.<Spinner>findViewById(R.id.stream_source_choice).setSelection(StreamSourceChoice.USB.ordinal()));
            inst.waitForIdleSync();
            inst.runOnMainSync(()->{
                Button check=button(activity,"Check USB connection");
                assertTrue("Explicit USB source exposes the device check",check.isShown());
                check.performClick();
                ScrollView options=activity.findViewById(R.id.studio_settings);
                options.fullScroll(View.FOCUS_DOWN);
            });
            inst.waitForIdleSync();
            capture(inst,activity,"wired-listing-04-device-check.png");
            brandAssets(inst,activity);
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
            // SurfaceView clears its own blank preview rectangle to transparent
            // black in an app-view render. Only that visually black background
            // may lose alpha for Play's 24-bit screenshot format; never erase
            // translucent colored keys, overlays, or other visible pixels.
            int[] row=new int[width];
            for (int y=0;y<height;y++) {
                bitmap.getPixels(row,0,width,0,y,width,1);
                for (int argb:row) assertTrue("Only opaque pixels or blank transparent black", (argb>>>24)==255 || argb==0);
            }
            bitmap.setHasAlpha(false);
            result[0]=bitmap;
        });
        assertNotNull(result[0]);
        try {sendImage(file,result[0],Bitmap.CompressFormat.PNG);}
        finally{result[0].recycle();}
    }

    // Distinct store icon and designed feature graphic, derived from the
    // actual launcher vector and the existing brand banner's colors/tagline.
    // They are never passed off as screenshots or live camera footage.
    private static void brandAssets(Instrumentation inst,MainActivity activity) throws Exception {
        Bitmap[] icon={null},feature={null};
        inst.runOnMainSync(()->{
            var drawable=activity.getDrawable(R.drawable.ic_wired);
            assertNotNull(drawable);
            icon[0]=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);
            icon[0].setHasAlpha(true);
            drawable.setBounds(0,0,512,512);drawable.draw(new Canvas(icon[0]));
            feature[0]=Bitmap.createBitmap(1024,500,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(feature[0]);
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new LinearGradient(0,0,1024,500,0xff0c1318,0xff18262b,Shader.TileMode.CLAMP));
            canvas.drawRect(0,0,1024,500,paint);
            paint.setShader(null);
            paint.setColor(0x1393a6a8);paint.setStrokeWidth(1);
            for(int x=44;x<1024;x+=44)canvas.drawLine(x,0,x,500,paint);
            for(int y=44;y<500;y+=44)canvas.drawLine(0,y,1024,y,paint);
            paint.setColor(0xff5ef2ba);paint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
            paint.setTextSize(22);canvas.drawText("WIRED CAMERA STREAMING",64,100,paint);
            paint.setColor(0xfff4fbf9);paint.setTextSize(72);canvas.drawText("PocketRoar",60,188,paint);
            paint.setColor(0xff5ef2ba);paint.setTextSize(86);canvas.drawText("Wired.",60,278,paint);
            paint.setColor(0xffaababb);paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
            paint.setTextSize(30);canvas.drawText("Camera on a cable.",65,348,paint);
            canvas.drawText("Phone on the uplink.",65,390,paint);
            paint.setColor(0xff405456);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);
            canvas.drawRoundRect(676,97,967,389,30,30,paint);
            paint.setStyle(Paint.Style.FILL);
            drawable.setBounds(680,101,963,385);drawable.draw(canvas);
        });
        try{
            sendImage("wired-app-icon.png",icon[0],Bitmap.CompressFormat.PNG);
            sendImage("wired-feature-graphic.jpg",feature[0],Bitmap.CompressFormat.JPEG);
        }finally{icon[0].recycle();feature[0].recycle();}
    }

    // Test-only output transfer to the isolated emulator host alias, with
    // an ephemeral nonce and bounded image payload. No production networking
    // changes, system screenshot, user credentials or off-device footage.
    private static void sendImage(String name,Bitmap bitmap,Bitmap.CompressFormat format) throws Exception {
        var args=InstrumentationRegistry.getArguments();
        String nonce=args.getString("wired_listing_nonce","");
        int port=Integer.parseInt(args.getString("wired_listing_output_port","0"));
        assertTrue("Disposable listing collector only",nonce.matches("wired-listing-[a-f0-9]{32}")&&port>1024&&port<=65535);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        assertTrue(bitmap.compress(format,100,bytes));
        byte[] data=bytes.toByteArray();
        assertTrue(data.length>1000 && data.length<8*1024*1024);
        try(Socket socket=new Socket()){
            socket.connect(new InetSocketAddress("10.0.2.2",port),5000);
            socket.setSoTimeout(5000);
            DataOutputStream out=new DataOutputStream(socket.getOutputStream());
            out.writeUTF(nonce);out.writeUTF(name);out.writeInt(data.length);out.write(data);out.flush();
            assertEquals("Host validated neutral image",1,new DataInputStream(socket.getInputStream()).readUnsignedByte());
        }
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
