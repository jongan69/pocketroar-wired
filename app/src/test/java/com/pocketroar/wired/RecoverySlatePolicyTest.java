package com.pocketroar.wired;

import org.junit.Test;
import static com.pocketroar.wired.RecoverySlatePolicy.Graphic.*;
import static com.pocketroar.wired.RecoverySlatePolicy.MicrophoneAction.*;
import static org.junit.Assert.*;

public final class RecoverySlatePolicyTest {
    @Test public void validStaticGraphicFitsUploadBudget() {
        assertEquals(USER_TEXTURE, RecoverySlatePolicy.graphic(true, false, 1920, 1080, 4096));
    }

    @Test public void fallbackForUndecodableAnimatedOversizedOrZeroDimensions() {
        assertEquals(BUILT_IN, RecoverySlatePolicy.graphic(false, false, 1280, 720, 4096));
        assertEquals(BUILT_IN, RecoverySlatePolicy.graphic(true, true, 1280, 720, 4096));
        assertEquals(BUILT_IN, RecoverySlatePolicy.graphic(true, false, 1280, 720, 1024));
        assertEquals(BUILT_IN, RecoverySlatePolicy.graphic(true, false, 0, 720, 4096));
        assertEquals(BUILT_IN, RecoverySlatePolicy.graphic(true, false, 2560, 1440, 4096));
        assertEquals(BUILT_IN, RecoverySlatePolicy.graphic(true, false, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
    }

    @Test public void keepMicRequiresConsentAndKnownRouteAndNeverUnmutes() {
        assertEquals(KEEP_CURRENT_STATE, RecoverySlatePolicy.microphone(true, true, false));
        assertEquals(MUTE, RecoverySlatePolicy.microphone(true, false, false));
        assertEquals(MUTE, RecoverySlatePolicy.microphone(false, true, false));
        assertEquals(KEEP_CURRENT_STATE, RecoverySlatePolicy.microphone(true, true, true));
        assertEquals(KEEP_CURRENT_STATE, RecoverySlatePolicy.microphone(false, false, true));
    }
}
