package com.pocketroar.wired;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

/** Inexpensive, read-only OS snapshots. No receiver registration, network probes, or wake locks. */
final class DeviceStatusReader {
    private final Context context;
    private final ConnectivityManager connectivity;
    private final PowerManager power;

    DeviceStatusReader(Context context) {
        this.context = context.getApplicationContext();
        connectivity = this.context.getSystemService(ConnectivityManager.class);
        power = this.context.getSystemService(PowerManager.class);
    }

    DeviceReadiness.Snapshot read() {
        DeviceReadiness.Link link = DeviceReadiness.Link.UNKNOWN;
        DeviceReadiness.Internet internet = DeviceReadiness.Internet.UNKNOWN;
        if (connectivity != null) {
            Network network = connectivity.getActiveNetwork();
            if (network == null) {
                link = DeviceReadiness.Link.OFFLINE;
            } else {
                NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
                // On handoff the old network can disappear between calls: don't report a false offline.
                if (caps != null) {
                    link = transport(caps);
                    internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        ? DeviceReadiness.Internet.VALIDATED : DeviceReadiness.Internet.UNVERIFIED;
                }
            }
        }

        int battery = -1;
        DeviceReadiness.Charging charging = DeviceReadiness.Charging.UNKNOWN;
        // Null receiver retrieves the system's existing sticky broadcast without subscribing.
        Intent lastBattery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (lastBattery != null) {
            int level = lastBattery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = lastBattery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0 && level <= scale) battery = Math.round(100f * level / scale);
            int plugged = lastBattery.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
            if (plugged >= 0) charging = plugged == 0
                ? DeviceReadiness.Charging.ON_BATTERY : DeviceReadiness.Charging.EXTERNAL_POWER;
        }

        DeviceReadiness.Heat heat = DeviceReadiness.Heat.UNKNOWN;
        if (power != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            heat = switch (power.getCurrentThermalStatus()) {
                case PowerManager.THERMAL_STATUS_NONE -> DeviceReadiness.Heat.NORMAL;
                case PowerManager.THERMAL_STATUS_LIGHT, PowerManager.THERMAL_STATUS_MODERATE ->
                    DeviceReadiness.Heat.WARM;
                case PowerManager.THERMAL_STATUS_SEVERE -> DeviceReadiness.Heat.HOT;
                case PowerManager.THERMAL_STATUS_CRITICAL, PowerManager.THERMAL_STATUS_EMERGENCY,
                    PowerManager.THERMAL_STATUS_SHUTDOWN -> DeviceReadiness.Heat.CRITICAL;
                default -> DeviceReadiness.Heat.UNKNOWN;
            };
        }
        return new DeviceReadiness.Snapshot(link, internet, battery, charging,
            power != null && power.isPowerSaveMode(), heat);
    }

    private static DeviceReadiness.Link transport(NetworkCapabilities caps) {
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return DeviceReadiness.Link.VPN;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return DeviceReadiness.Link.WIFI;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return DeviceReadiness.Link.MOBILE;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return DeviceReadiness.Link.WIRED;
        return DeviceReadiness.Link.OTHER;
    }
}
