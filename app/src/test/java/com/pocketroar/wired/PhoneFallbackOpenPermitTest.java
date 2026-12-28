package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneFallbackOpenPermitTest {
    @Test public void requiresConsentActualForegroundTypeCurrentVisibilityAndIsTerminal() {
        var refused=new PhoneFallbackOpenPermit(false);
        refused.visible(true); refused.foregroundCameraType(true);
        assertFalse(refused.getAsBoolean());
        var accepted=new PhoneFallbackOpenPermit(true);
        accepted.visible(true);
        assertFalse(accepted.getAsBoolean());
        accepted.foregroundCameraType(true);
        assertTrue(accepted.getAsBoolean());
        accepted.visible(false);
        assertTrue(accepted.getAsBoolean()); // Same typed foreground session survives Home.
        accepted.foregroundCameraType(true);
        assertFalse(accepted.getAsBoolean()); // Cannot promote while background.
        accepted.visible(true); accepted.foregroundCameraType(true);
        assertTrue(accepted.getAsBoolean());
        accepted.close();
        accepted.visible(true); accepted.foregroundCameraType(true);
        assertFalse(accepted.getAsBoolean());
    }
}
