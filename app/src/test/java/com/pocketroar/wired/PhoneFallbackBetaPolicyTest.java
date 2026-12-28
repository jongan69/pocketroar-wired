package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneFallbackBetaPolicyTest {
    @Test public void privateRealWiredOnlyAndExplicitRequestBeforeCameraType() {
        assertTrue(PhoneFallbackBetaPolicy.canOffer(true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,true,true,30));
        for(var mode:StreamPolicy.Mode.values()) if(mode!=StreamPolicy.Mode.LAB) {
            assertFalse(PhoneFallbackBetaPolicy.canOffer(true,mode,StreamSourceChoice.USB,false,true,true,36));
            assertFalse(PhoneFallbackBetaPolicy.canPromote(true,mode,36));
        }
        assertFalse(PhoneFallbackBetaPolicy.canOffer(false,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,true,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,true,true,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,StreamPolicy.Mode.LAB,StreamSourceChoice.PHONE_BACK,false,true,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,false,true,36));
        assertFalse(PhoneFallbackBetaPolicy.canOffer(true,StreamPolicy.Mode.LAB,StreamSourceChoice.USB,false,true,false,36));
        assertFalse(PhoneFallbackBetaPolicy.canPromote(false,StreamPolicy.Mode.LAB,36));
        assertFalse(PhoneFallbackBetaPolicy.canPromote(true,StreamPolicy.Mode.LAB,29));
        assertTrue(PhoneFallbackBetaPolicy.canPromote(true,StreamPolicy.Mode.LAB,30));
    }
}
