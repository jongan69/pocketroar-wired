package com.pocketroar.wired;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class StreamSafetyPreferencesTest {
    @Test public void absentSettingsUseSafeRequestedDefaults() {
        var value=StreamSafetyPreferences.read(Map.of());
        assertFalse(value.adaptiveBitrate());
        assertTrue(value.keepAlive());
        assertFalse(value.phoneFallback());
        assertFalse(value.labAdaptive());
        assertFalse(value.privateAdaptiveEnabled(true,StreamPolicy.Mode.LAB));
        assertTrue(StreamSafetyPreferences.read(Map.of(StreamSafetyPreferences.LAB_ADAPTIVE,true))
            .privateAdaptiveEnabled(true,StreamPolicy.Mode.LAB));
        assertFalse(value.privateAdaptiveEnabled(true,StreamPolicy.Mode.KICK));
        assertFalse(value.privateAdaptiveEnabled(false,StreamPolicy.Mode.LAB));
        assertTrue(value.recoveryEnabled(true,false,StreamSourceChoice.USB));
        assertFalse(value.recoveryEnabled(false,false,StreamSourceChoice.USB));
        assertFalse(value.recoveryEnabled(true,true,StreamSourceChoice.USB));
        assertFalse(value.recoveryEnabled(true,false,StreamSourceChoice.PHONE_BACK));
    }

    @Test public void storedChoicesWinAndMalformedPrivacyValuesNeverEnableSensors() {
        var value=StreamSafetyPreferences.read(Map.of(StreamSafetyPreferences.ADAPTIVE,false,
            StreamSafetyPreferences.KEEP_ALIVE,false,StreamSafetyPreferences.PHONE_FALLBACK,true));
        assertFalse(value.adaptiveBitrate()); assertFalse(value.keepAlive()); assertTrue(value.phoneFallback());
        assertTrue(StreamSafetyPreferences.read(Map.of(StreamSafetyPreferences.ADAPTIVE,true)).adaptiveBitrate());
        assertFalse(StreamSafetyPreferences.read(Map.of(StreamSafetyPreferences.ADAPTIVE,"true")).adaptiveBitrate());
        var malformed=StreamSafetyPreferences.read(Map.of(StreamSafetyPreferences.PHONE_FALLBACK,"true",
            StreamSafetyPreferences.KEEP_ALIVE,"true"));
        assertFalse(malformed.phoneFallback()); assertFalse(malformed.keepAlive());
    }

    @Test public void settingsNeverHideSessionOwnedSurfaceOrInterruptPermission() {
        assertTrue(StudioHomePolicy.canOpenSettings(false,false));
        assertFalse(StudioHomePolicy.canOpenSettings(true,false));
        assertFalse(StudioHomePolicy.canOpenSettings(false,true));
        assertFalse(StudioHomePolicy.settingsVisible(true,true));
        assertTrue(StudioHomePolicy.settingsVisible(true,false));
        assertFalse(StudioHomePolicy.settingsVisible(false,false));
    }

    @Test public void optionalPhoneCameraNeedsEveryCurrentEligibilityPredicate() {
        for(int failed=0;failed<8;failed++) {
            boolean[] v={true,true,true,true,true,true,true,false}; v[failed]=!v[failed];
            assertEquals(PhoneFallbackPolicy.Decision.KEEP_SLATE,
                PhoneFallbackPolicy.afterWiredLoss(v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7]));
        }
        assertEquals(PhoneFallbackPolicy.Decision.PHONE_BACK,
            PhoneFallbackPolicy.afterWiredLoss(true,true,true,true,true,true,true,false));
    }

    @Test public void backInterceptsOnlyVisibleIdleSettings() {
        assertTrue(StudioHomePolicy.interceptsBack(true,true,false));
        assertFalse(StudioHomePolicy.interceptsBack(false,true,false));
        assertFalse(StudioHomePolicy.interceptsBack(true,true,true));
        assertFalse(StudioHomePolicy.interceptsBack(true,false,false));
        assertFalse(StudioHomePolicy.interceptsBack(false,false,true));
    }
}
