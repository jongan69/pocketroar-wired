package com.pocketroar.wired;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.FeatureInfo;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Explicit emulator-only Camera2 preview: no external USB, no stream, or saved credentials. */
public final class NativePhonePreviewDeviceTest {
    private static final String CAMERA = Manifest.permission.CAMERA, MIC = Manifest.permission.RECORD_AUDIO;

    @Test public void noUsbPhoneCameraFirstLaunchPermissionDenyRetryAndFrontPreview() {
        assumeTrue("Only opt in on an isolated Android emulator with virtual front/back cameras",
            "true".equals(InstrumentationRegistry.getArguments().getString("phone_preview_lab"))
                && (Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish")));
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        var context = inst.getTargetContext();
        AccessibilityServiceInfo info = inst.getUiAutomation().getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        inst.getUiAutomation().setServiceInfo(info);
        try {
            FeatureInfo[] features = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), PackageManager.GET_CONFIGURATIONS).reqFeatures;
            boolean declaredUsb = false;
            if (features != null) for (FeatureInfo feature : features) {
                if (PackageManager.FEATURE_USB_HOST.equals(feature.name)) {
                    declaredUsb = true;
                    assertEquals("Merged APK cannot require USB host", 0, feature.flags & FeatureInfo.FLAG_REQUIRED);
                }
            }
            assertTrue("USB feature declaration retained as optional", declaredUsb);
        } catch (PackageManager.NameNotFoundException impossible) { throw new AssertionError(impossible); }
        assertNull("No UVC device is needed", UsbCameraSource.soleCamera(context));
        assertTrue("Configure an emulated back camera", PhoneCameraSource.available(context, StreamSourceChoice.PHONE_BACK));
        assertTrue("Configure an emulated front camera", PhoneCameraSource.available(context, StreamSourceChoice.PHONE_FRONT));
        assertEquals("Use fresh emulator app data, no permission pregrant", PackageManager.PERMISSION_DENIED,
            context.checkSelfPermission(CAMERA));
        assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(MIC));
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                Spinner source = activity.findViewById(R.id.stream_source_choice);
                assertEquals("Phone back camera", source.getSelectedItem().toString());
                assertFalse(button(activity,"Go live").isEnabled());
                button(activity,"Connect source").performClick();
            });
            // Deny both real system permission prompts. Do not simulate a grant or
            // invoke camera/stream internals from the fixture.
            permissionPrompt(inst, false); permissionPrompt(inst, false);
            await(inst, activity, "STANDBY", false, 6000);
            awaitPermissionDenial(inst, activity);
            assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(CAMERA));
            assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(MIC));
            inst.runOnMainSync(() -> {
                assertTrue(activity.<Spinner>findViewById(R.id.stream_source_choice).isEnabled());
                assertTrue(button(activity,"Connect source").isEnabled());
                button(activity,"Connect source").performClick();
            });
            // Retry via the actual Android permission UI. No Go live press.
            permissionPrompt(inst, true); permissionPrompt(inst, true);
            await(inst, activity, "PREVIEW", true, 22_000);
            assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(CAMERA));
            assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(MIC));
            inst.runOnMainSync(() -> {
                assertFalse(activity.<Spinner>findViewById(R.id.stream_source_choice).isEnabled());
                button(activity,"Stop").performClick();
                activity.<Spinner>findViewById(R.id.stream_source_choice).setSelection(StreamSourceChoice.PHONE_FRONT.ordinal());
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertFalse(button(activity,"Go live").isEnabled());
                button(activity,"Connect source").performClick();
            });
            await(inst, activity, "PREVIEW", true, 22_000);
            inst.runOnMainSync(() -> {
                button(activity,"Stop").performClick();
                assertFalse(button(activity,"Go live").isEnabled());
                assertTrue(activity.<Spinner>findViewById(R.id.stream_source_choice).isEnabled());
            });
        } finally { inst.runOnMainSync(activity::finish); }
    }

    private static void permissionPrompt(Instrumentation inst, boolean allow) {
        long end = SystemClock.uptimeMillis()+6000;
        String suffix = allow ? "permission_allow_foreground_only_button" : "permission_deny_button";
        while (SystemClock.uptimeMillis()<end) {
            AccessibilityNodeInfo root = inst.getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                for (String pkg : new String[]{"com.android.permissioncontroller", "com.google.android.permissioncontroller"}) {
                    for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(pkg+":id/"+suffix)) {
                        if (node.isEnabled() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            SystemClock.sleep(350); return;
                        }
                    }
                }
            }
            SystemClock.sleep(100);
        }
        fail("Did not find expected emulator permission controller action: " + suffix);
    }
    private static void await(Instrumentation inst, MainActivity activity, String badge, boolean go, long timeout) {
        long end=SystemClock.uptimeMillis()+timeout; boolean[] met={false};
        while (SystemClock.uptimeMillis()<end && !met[0]) {
            inst.runOnMainSync(() -> met[0] = badge.contentEquals(activity.<TextView>findViewById(R.id.monitor_state).getText())
                && button(activity,"Go live").isEnabled()==go);
            if (!met[0]) SystemClock.sleep(150);
        }
        assertTrue("Expected " + badge + " with Go live=" + go,met[0]);
    }
    private static void awaitPermissionDenial(Instrumentation inst, MainActivity activity) {
        long end = SystemClock.uptimeMillis() + 6000;
        boolean[] met = {false};
        while (SystemClock.uptimeMillis() < end && !met[0]) {
            inst.runOnMainSync(() -> met[0] = button(activity,"Connect source").isEnabled()
                && activity.<Spinner>findViewById(R.id.stream_source_choice).isEnabled()
                && containsText(activity.getWindow().getDecorView(), "Camera and microphone permission are required. Tap Connect source to retry."));
            if (!met[0]) SystemClock.sleep(100);
        }
        assertTrue("Permission-denial callback completed and retry was enabled", met[0]);
    }
    private static boolean containsText(View view, String text) {
        if (view instanceof TextView label && text.contentEquals(label.getText())) return true;
        if (view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            if (containsText(group.getChildAt(i), text)) return true;
        }
        return false;
    }
    private static Button button(MainActivity activity,String label) {
        Button result = find(activity.getWindow().getDecorView(),label);
        assertNotNull(label,result); return result;
    }
    private static Button find(View view,String label) {
        if (view instanceof Button b && label.equalsIgnoreCase(b.getText().toString())) return b;
        if (view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            Button b=find(group.getChildAt(i),label); if (b!=null) return b;
        }
        return null;
    }
}
