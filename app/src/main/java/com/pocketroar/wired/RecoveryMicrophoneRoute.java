package com.pocketroar.wired;

import java.util.List;

/** Session-local, deterministic preference policy; Android remains responsible for actual routing. */
final class RecoveryMicrophoneRoute {
    static final long RETRY_MS = 1_500;
    enum Kind { PHONE, USB, DEFAULT }
    record Input(int id, Kind kind) {}
    static final Input DEFAULT = new Input(-1, Kind.DEFAULT);

    private Input accepted, attempted;
    private long nextRetry;

    Input accepted() { return accepted; }

    Input fallback(List<Input> inputs) {
        return inputs.stream().filter(i -> i.kind == Kind.PHONE)
            .min(java.util.Comparator.comparingInt(Input::id)).orElse(DEFAULT);
    }

    private Input desired(List<Input> inputs, boolean cameraPresent) {
        if (cameraPresent) {
            // Android audio devices have no reliable portable VID/PID mapping to UVC.
            // A single USB input is unambiguous; retain a known selected one if another
            // input is attached mid-stream. After loss, never guess between multiple mics.
            List<Input> usb = inputs.stream().filter(i -> i.kind == Kind.USB).collect(java.util.stream.Collectors.toList());
            if (usb.size() == 1) return usb.get(0);
            if (accepted != null && accepted.kind == Kind.USB && usb.contains(accepted)) return accepted;
        }
        return fallback(inputs);
    }

    Input next(List<Input> inputs, boolean cameraPresent, long now, boolean force) {
        if (accepted != null && accepted.kind != Kind.DEFAULT && !inputs.contains(accepted)) accepted = null;
        Input target = desired(inputs, cameraPresent);
        if (!force && target.equals(accepted)) return null;
        if (!force && target.equals(attempted) && now < nextRetry) return null;
        return target;
    }

    void applied(Input target, boolean success, long now) {
        attempted = target;
        // A failure must never be reported as having routed audio.
        if (success) accepted = target;
        else { accepted = null; nextRetry = now + RETRY_MS; }
        if (success) nextRetry = 0;
    }

    void fallbackApplied(Input target, boolean success) {
        if (success) accepted = target;
    }
}
