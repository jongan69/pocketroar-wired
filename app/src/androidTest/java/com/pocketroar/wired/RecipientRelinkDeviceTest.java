package com.pocketroar.wired;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipFile;
import org.junit.Test;
import static org.junit.Assert.*;

/** Only in disposable recipient-built/re-signed app, never shipping AAR. */
public final class RecipientRelinkDeviceTest {
    @Test public void recipientModifiedLibusbLoadsThroughActualUvcWrapper() throws Exception {
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        var context=inst.getTargetContext();
        assertFalse(BuildConfig.DEBUG);
        assertFalse(BuildConfig.WIRED_DEBUG_MODE);
        try(ZipFile apk=new ZipFile(context.getApplicationInfo().sourceDir)) {
            String marker="-pocketroar-recipient-relink-fixture";
            String[] abis=android.os.Process.is64Bit()?Build.SUPPORTED_64_BIT_ABIS:Build.SUPPORTED_32_BIT_ABIS;
            boolean found=false;
            for(String abi:abis) {
                var entry=apk.getEntry("lib/"+abi+"/libusb1.0.so");
                if(entry==null)continue;
                try(var stream=apk.getInputStream(entry)) {
                    assertTrue(new String(stream.readAllBytes(),StandardCharsets.ISO_8859_1).contains(marker));
                }
                found=true; break;
            }
            assertTrue("Process ABI contains actual modified LGPL library",found);
        }
        // Initializes the real Java wrapper and native JNI registration.
        Class.forName("com.serenegiant.usb.UVCCamera",true,context.getClassLoader());
        Class.forName("com.serenegiant.usb.UVCControl",true,context.getClassLoader());
        MainActivity a=(MainActivity)inst.startActivitySync(new Intent(context,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(()->assertTrue(a.findViewById(R.id.device_status).isShown()));
        } finally {inst.runOnMainSync(a::finish);}
    }
}
