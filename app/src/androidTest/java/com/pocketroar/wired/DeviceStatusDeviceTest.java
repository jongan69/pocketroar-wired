package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.app.Activity;
import android.os.PatternMatcher;
import android.widget.Button;
import android.graphics.SurfaceTexture;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicInteger;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Entry-point smoke: no camera, credentials, network requests or publish actions. */
@PortableMediaLab
public final class DeviceStatusDeviceTest {
    @Test public void launchDisplaysAccessibleDeviceStatusBeforeConnecting() throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
            MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                TextView status = activity.findViewById(R.id.device_status);
                assertTrue(status.isShown());
                assertTrue(status.getText().length() > 0);
                assertEquals(status.getText().toString(), status.getContentDescription().toString());
                assertEquals(2, status.getMinLines());
                assertEquals(2, status.getMaxLines());
            });
            verifyPrivacyLinkWithoutNetwork(inst, activity);
            String graphic=activity.getString(R.string.graphic_ready_disclosure);
            String consent=activity.getString(R.string.broadcast_privacy_confirmation);
            assertTrue(graphic.contains("outgoing video"));
            for (String term : new String[]{"live video","microphone audio","selected graphic","stream key","chosen destination","public","retain"}) {
                assertTrue(consent.contains(term));
            }
            inst.runOnMainSync(() -> assertTrue(activity.findViewById(R.id.open_source_notices).isEnabled()));
            String index=LegalNotices.read(inst.getTargetContext().getAssets(),"legal/runtime/index.json");
            assertTrue(index.contains("org.slf4j:slf4j-api:2.0.18"));
            assertTrue(index.contains("org.bouncycastle:bcprov-jdk15to18:1.87"));
            for (String module : new String[]{"bcpkix","bcprov","bctls","bcutil"}) {
                assertTrue(index.contains("org.bouncycastle:"+module+"-jdk15to18:1.87"));
                assertTrue(!index.contains("org.bouncycastle:"+module+"-jdk15to18:1.84"));
            }
            assertTrue(LegalNotices.read(inst.getTargetContext().getAssets(),"legal/licenses/LOCAL-SOURCE-AND-RELINK.txt").contains("b789e93cb6cbcd4a0e5528e82da58c964de567a1"));
        } finally {
            inst.runOnMainSync(activity::finish);
        }
        verifyStoppedUsbScansCannotRevive(inst);
        RootEncoderLoggingDeviceProbe.requireNoLeaks();
    }

    // Intercept the actual app's external intent before any browser or network
    // action. The portable qualification must stay fully local.
    private static void verifyPrivacyLinkWithoutNetwork(Instrumentation inst, MainActivity activity) {
        IntentFilter filter = new IntentFilter(Intent.ACTION_VIEW);
        filter.addDataScheme("https");
        filter.addDataAuthority("pages.jongan.com", null);
        filter.addDataPath("/pocketroar-wired/", PatternMatcher.PATTERN_LITERAL);
        Instrumentation.ActivityMonitor monitor = inst.addMonitor(filter,
            new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
        try {
            inst.runOnMainSync(() -> {
                Button privacyPolicy = activity.findViewById(R.id.privacy_policy);
                assertTrue(privacyPolicy.isEnabled());
                assertEquals("Privacy policy", privacyPolicy.getText().toString());
                assertTrue(privacyPolicy.performClick());
            });
            inst.waitForIdleSync();
            assertEquals(1, monitor.getHits());
        } finally {
            inst.removeMonitor(monitor);
        }
    }

    // Actual production UsbCameraSource start/stop, not a mocked helper. This portable
    // lane must never open a physical camera; verify no video-class USB attachment.
    private static void verifyStoppedUsbScansCannotRevive(Instrumentation inst) {
        UsbManager manager = inst.getTargetContext().getSystemService(UsbManager.class);
        if (manager != null) for (UsbDevice device : manager.getDeviceList().values()) {
            assertTrue("Portable test must not have a physical USB camera",
                device.getDeviceClass() != UsbConstants.USB_CLASS_VIDEO);
            for (int i = 0; i < device.getInterfaceCount(); i++) {
                assertTrue("Portable test must not have a physical USB camera",
                    device.getInterface(i).getInterfaceClass() != UsbConstants.USB_CLASS_VIDEO);
            }
        }
        AtomicInteger oldWaiting = new AtomicInteger();
        AtomicInteger currentWaiting = new AtomicInteger();
        AtomicInteger terminal = new AtomicInteger();
        UsbCameraSource[] sources = new UsbCameraSource[2];
        SurfaceTexture[] textures = new SurfaceTexture[2];
        int[] stoppedCount = new int[1];
        try {
            inst.runOnMainSync(() -> {
                Handler ui = new Handler(Looper.getMainLooper());
                sources[0] = new UsbCameraSource(inst.getTargetContext(), ui, observer(oldWaiting, terminal));
                textures[0] = new SurfaceTexture(false);
                sources[0].start(textures[0]);
                assertTrue(sources[0].isRunning());
                sources[0].stop();
                assertTrue(!sources[0].isRunning());
                stoppedCount[0] = oldWaiting.get();
                sources[1] = new UsbCameraSource(inst.getTargetContext(), ui, observer(currentWaiting, terminal));
                textures[1] = new SurfaceTexture(false);
                sources[1].start(textures[1]);
            });
            SystemClock.sleep(1600); // Let both old and current Handler scan callbacks run.
            inst.waitForIdleSync();
            assertEquals(stoppedCount[0], oldWaiting.get());
            assertTrue(currentWaiting.get() >= 2);
            assertEquals(0, terminal.get());
        } finally {
            inst.runOnMainSync(() -> {
                for (int i = 0; i < sources.length; i++) {
                    if (sources[i] != null) sources[i].stop();
                    if (textures[i] != null) textures[i].release();
                }
            });
        }
        int count = currentWaiting.get();
        SystemClock.sleep(1200);
        inst.waitForIdleSync();
        assertEquals(count, currentWaiting.get());
        assertEquals(0, terminal.get());
    }

    private static UsbCameraSource.Observer observer(AtomicInteger waiting, AtomicInteger terminal) {
        return new UsbCameraSource.Observer() {
            @Override public void waiting(String message) { waiting.incrementAndGet(); }
            @Override public void ready(String message) { terminal.incrementAndGet(); }
            @Override public void lost(String message) { terminal.incrementAndGet(); }
        };
    }
}
