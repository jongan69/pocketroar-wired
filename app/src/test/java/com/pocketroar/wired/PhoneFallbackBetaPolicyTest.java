package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneFallbackBetaPolicyTest {
    @Test public void ownerFlagDoesNotRemoveRealWiredEngineeringAndConsentGates() {
        assertTrue(PhoneFallbackBetaPolicy.canOffer(true,false,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,true,true,30));
        for(var mode:StreamPolicy.Mode.values()) if(mode!=StreamPolicy.Mode.LAB) {
            assertFalse(PhoneFallbackBetaPolicy.canOffer(true,false,mode,StreamSourceChoice.USB,false,true,true,36));
            assertFalse(PhoneFallbackBetaPolicy.canPromote(true,false,true,true,mode,36));
            boolean previouslyOffered=mode==StreamPolicy.Mode.KICK || mode==StreamPolicy.Mode.CUSTOM || mode==StreamPolicy.Mode.TIKTOK;
            assertEquals(previouslyOffered,PhoneFallbackBetaPolicy.canOffer(true,true,mode,StreamSourceChoice.USB,false,true,true,36));
            assertEquals(previouslyOffered,PhoneFallbackBetaPolicy.canPromote(true,true,true,true,mode,36));
            assertFalse(PhoneFallbackBetaPolicy.canPromote(false,true,true,true,mode,36));
            assertFalse(PhoneFallbackBetaPolicy.canPromote(true,true,true,false,mode,36));
        }
        assertFalse(PhoneFallbackBetaPolicy.canOffer(false,true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,true,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,true,true,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,true,StreamPolicy.Mode.LAB,StreamSourceChoice.PHONE_BACK,false,true,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,false,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,true,false,36));
        assertFalse(PhoneFallbackBetaPolicy.canPromote(true,true,false,true,StreamPolicy.Mode.LAB,36));
        assertFalse(PhoneFallbackBetaPolicy.canPromote(true,true,true,true,StreamPolicy.Mode.LAB,29));
        assertTrue(PhoneFallbackBetaPolicy.canPromote(true,false,true,true,StreamPolicy.Mode.LAB,30));
    }
}
