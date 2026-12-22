package com.pocketroar.wired;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

/** Exercises actual AndroidKeyStore using disposable test credentials only. */
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public final class DestinationVaultDeviceTest {
    @Test public void seedDisposableUpdateFixture() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        DestinationVault vault = new DestinationVault(context,"wired-test-update");
        assertTrue(vault.save(StreamPolicy.Mode.KICK,"rtmps://test.global-contribute.live-video.net","disposable-update-only",true));
    }
    @Test public void verifyDisposableUpdateFixture() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        DestinationVault vault = new DestinationVault(context,"wired-test-update");
        try {
            DestinationVault.Destination stored = vault.load(StreamPolicy.Mode.KICK,true);
            assertNotNull(stored);
            assertEquals("disposable-update-only",stored.key());
        } finally { vault.forget(StreamPolicy.Mode.KICK); }
    }
    @Test public void persistsPerPlatformEncryptedAndForgetsOneOnly() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String namespace = "wired-test-destinations";
        String server = "rtmps://test.global-contribute.live-video.net";
        String kickKey = "disposable-kick-fixture";
        String tiktokKey = "disposable-tt-fixture";
        DestinationVault a = new DestinationVault(context,namespace);
        try {
            assertTrue(a.save(StreamPolicy.Mode.KICK,server,kickKey,true));
            assertTrue(a.save(StreamPolicy.Mode.TIKTOK,"rtmps://test.tiktok.com/live",tiktokKey,true));
            assertFalse(a.save(StreamPolicy.Mode.LAB,"rtmp://127.0.0.1/live","test",true));
            DestinationVault b = new DestinationVault(context,namespace);
            assertEquals(kickKey,b.load(StreamPolicy.Mode.KICK,true).key());
            assertEquals(tiktokKey,b.load(StreamPolicy.Mode.TIKTOK,true).key());
            assertNull(b.load(StreamPolicy.Mode.LAB,true));
            for (Object value:context.getSharedPreferences(namespace,Context.MODE_PRIVATE).getAll().values()) {
                assertFalse(value.toString().contains(kickKey));
                assertFalse(value.toString().contains(tiktokKey));
                assertFalse(value.toString().contains(server));
            }
            assertTrue(b.forget(StreamPolicy.Mode.KICK));
            assertNull(a.load(StreamPolicy.Mode.KICK,true));
            assertEquals(tiktokKey,a.load(StreamPolicy.Mode.TIKTOK,true).key());
        } finally {
            a.forget(StreamPolicy.Mode.KICK);
            a.forget(StreamPolicy.Mode.TIKTOK);
        }
    }
}
