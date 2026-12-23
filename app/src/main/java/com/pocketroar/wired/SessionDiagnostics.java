package com.pocketroar.wired;

import java.util.Locale;

/** Fixed-space, UI-thread-only, process-local summary. Accepts no destination or identifying strings. */
final class SessionDiagnostics {
    private static final class Counter {
        private long sum;
        private long previous;
        private boolean known;

        void observe(long value) {
            if (value < 0) return;
            // Each engine starts at zero. After a counter reset, keep the observed old total.
            sum = add(sum, !known || value < previous ? value : value - previous);
            previous = value;
            known = true;
        }

        String label() { return known ? Long.toString(sum) : "—"; }
    }

    private final long start;
    private long stop = -1;
    private final Counter video = new Counter(), audio = new Counter();
    private final Counter videoDropped = new Counter(), audioDropped = new Counter();
    private long throughput = -1, throughputPeak = -1, queuePeak = -1;
    private NetworkPressureMonitor.Status pressure;
    private long pressureChanges;
    private int target, fps;
    private DeviceReadiness.Link link;
    private DeviceReadiness.Internet internet;
    private DeviceReadiness.Heat heat;
    private DeviceReadiness.Charging charging;
    private int batteryStart = -1, batteryLast = -1;
    private boolean batterySaverKnown, batterySaver;
    private long linkChanges, validationChanges, heatChanges, powerChanges, saverChanges;

    SessionDiagnostics(long now, int target, int fps) {
        start = Math.max(0, now);
        request(target, fps);
    }

    void request(int target, int fps) {
        if (stop >= 0) return;
        if (target > 0) this.target = target;
        if (fps > 0) this.fps = fps;
    }

    void packets(long video, long audio, long videoDropped, long audioDropped) {
        if (stop >= 0) return;
        this.video.observe(video);
        this.audio.observe(audio);
        this.videoDropped.observe(videoDropped);
        this.audioDropped.observe(audioDropped);
    }

    void throughput(long bps) {
        if (stop >= 0 || bps < 0) return;
        throughput = bps;
        throughputPeak = Math.max(throughputPeak, bps);
    }

    void queue(long bytes) {
        if (stop >= 0 || bytes < 0) return;
        queuePeak = Math.max(queuePeak, bytes);
    }

    void networkPressure(NetworkPressureMonitor.Status value) {
        if (stop >= 0 || value == null) return;
        if (pressure != null && pressure != value) pressureChanges = add(pressureChanges,1);
        pressure = value;
    }

    void device(DeviceReadiness.Snapshot s) {
        if (stop >= 0 || s == null) return;
        if (s.link() != DeviceReadiness.Link.UNKNOWN) {
            if (link != null && link != s.link()) linkChanges = add(linkChanges, 1);
            link = s.link();
        }
        if (s.internet() != DeviceReadiness.Internet.UNKNOWN) {
            if (internet != null && internet != s.internet()) validationChanges = add(validationChanges, 1);
            internet = s.internet();
        }
        if (s.heat() != DeviceReadiness.Heat.UNKNOWN) {
            if (heat != null && heat != s.heat()) heatChanges = add(heatChanges, 1);
            heat = s.heat();
        }
        if (s.charging() != DeviceReadiness.Charging.UNKNOWN) {
            if (charging != null && charging != s.charging()) powerChanges = add(powerChanges, 1);
            charging = s.charging();
        }
        if (s.battery() >= 0 && s.battery() <= 100) {
            if (batteryStart < 0) batteryStart = s.battery();
            batteryLast = s.battery();
        }
        if (batterySaverKnown && batterySaver != s.batterySaver()) saverChanges = add(saverChanges, 1);
        batterySaver = s.batterySaver();
        batterySaverKnown = true;
    }

    void finish(long now) {
        if (stop < 0) stop = Math.max(start, now);
    }

    String describe(long now) {
        long seconds = (Math.max(start, stop < 0 ? now : stop) - start) / 1000;
        return (stop < 0 ? "Current attempt • " : "Last attempt • ")
            + String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            + "\n\nVideo packets: " + video.label() + " sent / " + videoDropped.label() + " dropped"
            + "\nAudio packets: " + audio.label() + " sent / " + audioDropped.label() + " dropped"
            + "\nRequested video: " + rate(target > 0 ? target : -1) + " • "
            + (fps > 0 ? fps + " fps cap" : "—")
            + "\nMeasured upload: " + rate(throughput) + " last / " + rate(throughputPeak) + " peak"
            + "\nPeak queue: " + (queuePeak >= 0 ? queuePeak / 1024 + " KiB" : "—")
            + "\nSender pressure: " + label(pressure) + " • " + change(pressure,pressureChanges,"changes")
            + "\n\nNetwork: " + label(link) + " • " + change(link, linkChanges, "link changes")
            + "\nInternet validation: " + label(internet) + " • " + change(internet, validationChanges, "changes")
            + "\nThermal: " + label(heat) + " • " + change(heat, heatChanges, "changes")
            + "\nBattery: " + (batteryStart < 0 ? "—" : batteryStart + "% → " + batteryLast + "%")
            + "\nPower: " + label(charging) + " • " + change(charging, powerChanges, "changes")
            + "\nBattery saver: " + (!batterySaverKnown ? "—" : (batterySaver ? "on" : "off") + " • " + saverChanges + " changes")
            + "\n\nSnapshot from local samples. Packet counts do not confirm viewer playback.";
    }

    private static String change(Enum<?> e, long changes, String unit) {
        return e == null ? "—" : changes + " " + unit;
    }

    private static String label(Enum<?> value) {
        if (value == null) return "—";
        return value == DeviceReadiness.Link.WIFI ? "Wi-Fi"
            : value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String rate(long bps) { return bps < 0 ? "—" : bps / 1_000 + " kb/s"; }

    private static long add(long a, long b) {
        return b > Long.MAX_VALUE - a ? Long.MAX_VALUE : a + b;
    }
}
