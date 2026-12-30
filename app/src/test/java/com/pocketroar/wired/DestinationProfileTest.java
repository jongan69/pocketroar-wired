package com.pocketroar.wired;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class DestinationProfileTest {
    @Test public void publicAndEngineeringProfilesDoNotWidenPrivateModes() {
        assertEquals(List.of(StreamPolicy.Mode.KICK,StreamPolicy.Mode.YOUTUBE,StreamPolicy.Mode.TWITCH,StreamPolicy.Mode.CUSTOM),
            DestinationProfile.offered(false).stream().map(DestinationProfile::mode).toList());
        assertEquals(6,DestinationProfile.offered(true).size());
        assertEquals(6,DestinationProfile.offered(true).stream().map(DestinationProfile::mode).distinct().count());
    }
    @Test public void existingStoredIdentityAndNewProfileRoundTripIndependentOfPosition() {
        for (boolean engineering : new boolean[]{false,true}) {
            var profiles=DestinationProfile.offered(engineering);
            for(var profile:profiles) if(profile.mode()!=StreamPolicy.Mode.LAB) {
                assertEquals(profile,DestinationProfile.selected(profiles,DestinationProfile.restoredIndex(profiles,profile.mode().name())));
            }
            for(String invalid:new String[]{null,"LAB","obsolete","PUMPFUN"}) {
                assertEquals(StreamPolicy.Mode.KICK,DestinationProfile.selected(profiles,DestinationProfile.restoredIndex(profiles,invalid)).mode());
            }
        }
        assertEquals(StreamPolicy.Mode.KICK,DestinationProfile.selected(DestinationProfile.offered(false),DestinationProfile.restoredIndex(DestinationProfile.offered(false),"TIKTOK")).mode());
    }
    @Test public void chatAvailabilityFollowsVariantAndDashboardLinksContainNoCredentials() {
        for(var profile:DestinationProfile.offered(true)) {
            assertEquals(profile.mode()==StreamPolicy.Mode.KICK,DestinationProfile.hasDock(profile.mode(), false));
            assertEquals(profile.mode()==StreamPolicy.Mode.KICK || profile.mode()==StreamPolicy.Mode.YOUTUBE,
                DestinationProfile.hasDock(profile.mode(), true));
            if(profile.dashboard()!=null) {
                var uri=java.net.URI.create(profile.dashboard());
                assertEquals("https",uri.getScheme());
                assertNull(uri.getRawUserInfo());assertNull(uri.getRawQuery());assertNull(uri.getRawFragment());
            }
        }
    }
    @Test public void invalidSelectionNeverSilentlyBecomesKick() {
        assertThrows(IllegalArgumentException.class, () -> DestinationProfile.selected(DestinationProfile.offered(false),-1));
        assertThrows(IllegalArgumentException.class, () -> DestinationProfile.selected(DestinationProfile.offered(false),4));
    }
}
