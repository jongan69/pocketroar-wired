package com.pocketroar.wired;

import org.junit.Test;

import static com.pocketroar.wired.DeviceReadiness.Alert.*;
import static org.junit.Assert.*;

public class DeviceReadinessTest {
    private DeviceReadiness.Snapshot sample(DeviceReadiness.Link link, DeviceReadiness.Internet internet,
                                             int battery, DeviceReadiness.Charging charging,
                                             boolean batterySaver, DeviceReadiness.Heat heat) {
        return new DeviceReadiness.Snapshot(link, internet, battery, charging, batterySaver, heat);
    }

    @Test public void offlineWarnsPublicButNotLoopbackLab() {
        var s = sample(DeviceReadiness.Link.OFFLINE, DeviceReadiness.Internet.UNKNOWN, 50,
            DeviceReadiness.Charging.ON_BATTERY, false, DeviceReadiness.Heat.UNKNOWN);
        assertEquals(NO_NETWORK, DeviceReadiness.alert(s, false));
        assertEquals(NONE, DeviceReadiness.alert(s, true));
    }

    @Test public void captivePortalWarnsPublicButNotPrivateLab() {
        var s = sample(DeviceReadiness.Link.WIFI, DeviceReadiness.Internet.UNVERIFIED, 70,
            DeviceReadiness.Charging.EXTERNAL_POWER, false, DeviceReadiness.Heat.NORMAL);
        assertEquals(UNVERIFIED_INTERNET, DeviceReadiness.alert(s, false));
        assertEquals(NONE, DeviceReadiness.alert(s, true));
    }

    @Test public void criticalThermalsTakePriorityEvenInLab() {
        var s = sample(DeviceReadiness.Link.OFFLINE, DeviceReadiness.Internet.UNKNOWN, 1,
            DeviceReadiness.Charging.ON_BATTERY, true, DeviceReadiness.Heat.CRITICAL);
        assertEquals(CRITICAL_HEAT, DeviceReadiness.alert(s, false));
        assertEquals(CRITICAL_HEAT, DeviceReadiness.alert(s, true));
    }

    @Test public void lowBatteryBoundaryAndPowerState() {
        var link = DeviceReadiness.Link.MOBILE;
        var internet = DeviceReadiness.Internet.VALIDATED;
        var heat = DeviceReadiness.Heat.NORMAL;
        assertEquals(LOW_BATTERY, DeviceReadiness.alert(sample(link, internet, 15,
            DeviceReadiness.Charging.ON_BATTERY, false, heat), false));
        assertEquals(NONE, DeviceReadiness.alert(sample(link, internet, 16,
            DeviceReadiness.Charging.ON_BATTERY, false, heat), false));
        assertEquals(NONE, DeviceReadiness.alert(sample(link, internet, 5,
            DeviceReadiness.Charging.EXTERNAL_POWER, false, heat), false));
    }

    @Test public void hotPhoneWarnsEvenWithValidatedNetworkAndExternalPower() {
        var s = sample(DeviceReadiness.Link.MOBILE, DeviceReadiness.Internet.VALIDATED, 100,
            DeviceReadiness.Charging.EXTERNAL_POWER, false, DeviceReadiness.Heat.HOT);
        assertEquals(HOT_PHONE, DeviceReadiness.alert(s, false));
    }

    @Test public void unknownReadingsDontCreateFalseWarnings() {
        var s = sample(DeviceReadiness.Link.UNKNOWN, DeviceReadiness.Internet.UNKNOWN, -1,
            DeviceReadiness.Charging.UNKNOWN, true, DeviceReadiness.Heat.UNKNOWN);
        assertEquals(BATTERY_SAVER, DeviceReadiness.alert(s, false));
        assertEquals(NONE, DeviceReadiness.alert(sample(s.link(), s.internet(), s.battery(), s.charging(), false, s.heat()), false));
    }
}
