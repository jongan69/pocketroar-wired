package com.pocketroar.wired;

/** Advisory-only policy; independent of Android and the publishing state machine. */
final class DeviceReadiness {
    enum Link { UNKNOWN, OFFLINE, WIFI, MOBILE, WIRED, VPN, OTHER }
    enum Internet { UNKNOWN, UNVERIFIED, VALIDATED }
    enum Charging { UNKNOWN, ON_BATTERY, EXTERNAL_POWER }
    enum Heat { UNKNOWN, NORMAL, WARM, HOT, CRITICAL }
    enum Alert { CRITICAL_HEAT, NO_NETWORK, HOT_PHONE, LOW_BATTERY, UNVERIFIED_INTERNET,
                 BATTERY_SAVER, NONE }

    record Snapshot(Link link, Internet internet, int battery, Charging charging,
                    boolean batterySaver, Heat heat) {}

    private DeviceReadiness() {}

    static Alert alert(Snapshot s, boolean localLab) {
        if (s.heat == Heat.CRITICAL) return Alert.CRITICAL_HEAT;
        // The lab may use adb reverse/loopback with no active Android default network.
        if (!localLab && s.link == Link.OFFLINE) return Alert.NO_NETWORK;
        if (s.heat == Heat.HOT) return Alert.HOT_PHONE;
        if (s.charging == Charging.ON_BATTERY && s.battery >= 0 && s.battery <= 15)
            return Alert.LOW_BATTERY;
        if (!localLab && s.internet == Internet.UNVERIFIED) return Alert.UNVERIFIED_INTERNET;
        if (s.batterySaver) return Alert.BATTERY_SAVER;
        return Alert.NONE;
    }
}
