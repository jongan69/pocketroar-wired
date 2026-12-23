package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Entry-point smoke: no camera, credentials, network requests or publish actions. */
@PortableMediaLab
public final class DeviceStatusDeviceTest {
    @Test public void launchDisplaysAccessibleDeviceStatusBeforeConnecting() {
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
        } finally {
            inst.runOnMainSync(activity::finish);
        }
    }
}
