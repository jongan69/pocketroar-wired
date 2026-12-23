package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.Spinner;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Private candidate UI fence only; does not prepare a source, use audio or open any destination. */
public final class PerfIsolationDeviceTest {
    @Test public void candidateOffersOnlyPrivateLabAndDirectPathStartsOff() {
        assumeTrue(BuildConfig.DIRECT_UVC_AVAILABLE);
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(),
            MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                assertEquals("com.pocketroar.wired.perf", activity.getPackageName());
                List<View> views = new ArrayList<>();
                collect(activity.getWindow().getDecorView(), views);
                Spinner destination = views.stream().filter(Spinner.class::isInstance).map(Spinner.class::cast)
                    .filter(s -> "Private Wi-Fi lab".equals(s.getItemAtPosition(0))).findFirst().orElseThrow();
                assertEquals(1, destination.getCount());
                CheckBox direct = views.stream().filter(CheckBox.class::isInstance).map(CheckBox.class::cast)
                    .filter(c -> activity.getString(R.string.direct_uvc_experiment).contentEquals(c.getText()))
                    .findFirst().orElseThrow();
                assertTrue(direct.isShown());
                assertFalse(direct.isChecked());
            });
        } finally {
            inst.runOnMainSync(activity::finish);
        }
    }

    private static void collect(View view, List<View> views) {
        views.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), views);
    }
}
