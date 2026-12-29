package com.pocketroar.wired;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Session-local, deterministic preference policy; Android remains responsible for actual routing. */
final class RecoveryMicrophoneRoute {
    static final long RETRY_MS = 1_500;
    enum Kind { PHONE, USB, DEFAULT }
    record Input(int id, Kind kind) {}
    static final Input DEFAULT = new Input(-1, Kind.DEFAULT);

    /**
     * Exact current presented UVC attachment, not merely camera model or presence.
     * Caller must obtain key from the actual device name/ID/VID/PID and verify
     * that its audio streaming input interface is the sole unambiguous USB
     * capture attachment in the current host topology. This is conservative
     * topology evidence, not an Android AudioRecord actual-routing guarantee.
     */
    record CameraAttachment(String key, boolean hasCaptureInterface, boolean uniqueCaptureAttachment) {
        boolean qualified() {
            return key != null && !key.trim().isEmpty() && hasCaptureInterface && uniqueCaptureAttachment;
        }
    }

    // Keep the camera association in one testable policy; the caller supplies
    // the live USB host topology reader, never an inferred vendor match.
    static CameraAttachment attachedCamera(CameraRecovery recovery,
            java.util.function.Function<CameraRecovery.Identity, UsbCaptureTopology.Presented> readTopology) {
        // A video-only stall is not a physical microphone detach. Preserve
        // the last presented identity only with an exact current host witness.
        // New or ambiguous USB hardware cannot inherit the previous route.
        CameraRecovery.Identity current = recovery == null ? null : recovery.lastPresentedIdentity();
        if (current == null) return null;
        UsbCaptureTopology.Presented topology = readTopology.apply(current);
        if (topology == null || !current.equals(topology.identity())) return null;
        return new CameraAttachment(current.toString(),
            topology.hasCaptureInterface(), topology.uniqueCaptureAttachment());
    }

    private Input accepted, attempted;
    private String lastCameraKey;
    private Set<Integer> previousUsb = new HashSet<>();
    private final Set<Integer> retiredUsb = new HashSet<>();
    private final Set<Integer> removedSinceSnapshot = new HashSet<>();
    private long nextRetry;

    Input accepted() { return accepted; }

    Input fallback(List<Input> inputs) {
        return inputs.stream().filter(i -> i.kind == Kind.PHONE)
            .min(java.util.Comparator.comparingInt(Input::id)).orElse(DEFAULT);
    }

    private static Set<Integer> usbIds(List<Input> inputs) {
        Set<Integer> ids = new HashSet<>();
        for (Input input : inputs) if (input.kind == Kind.USB) ids.add(input.id);
        return ids;
    }

    /** Only an exact USB AUDIO removal callback from the current session,
     * not a change of video identity, witnesses that this Android port ended.
     * The same integer ID may already be reused before the next query. */
    void removedUsbInput(int id) {
        removedSinceSnapshot.add(id);
        retiredUsb.remove(id);
        previousUsb.remove(id);
        if (accepted != null && accepted.kind == Kind.USB && accepted.id == id) accepted = null;
        if (attempted != null && attempted.kind == Kind.USB && attempted.id == id) {
            attempted = null;
            nextRetry = 0;
        }
    }

    private void observeAttachment(List<Input> inputs, CameraAttachment camera) {
        Set<Integer> currentUsb = usbIds(inputs);
        // Only a subsequently observed disappearance of the Android audio
        // port allows that ID to represent a fresh input. A reused ID without
        // a removal witness remains deliberately held.
        retiredUsb.retainAll(currentUsb);
        String key = camera == null || camera.key == null || camera.key.trim().isEmpty() ? null : camera.key;
        if (lastCameraKey != null && !Objects.equals(lastCameraKey, key)) {
            Set<Integer> retired = new HashSet<>(previousUsb);
            // If the previous image has been lost, an input already visible
            // at the first loss snapshot cannot be associated with a new
            // camera. Wait for removal or a fresh, uniquely attributable port.
            if (key == null) retired.addAll(currentUsb);
            retired.retainAll(currentUsb);
            retired.removeAll(removedSinceSnapshot); // exact callback survives rapid ID reuse
            retiredUsb.addAll(retired);
            attempted = null;
            nextRetry = 0;
        }
        removedSinceSnapshot.clear();
        lastCameraKey = key;
        previousUsb = currentUsb;
    }

    private Input desired(List<Input> inputs, CameraAttachment camera) {
        if (camera != null && camera.qualified()) {
            // No portable AudioDeviceInfo VID/PID correspondence. Require
            // independently validated host topology AND exactly one current
            // USB input, not just one non-retired input among several.
            List<Input> usb = inputs.stream().filter(i -> i.kind == Kind.USB).collect(java.util.stream.Collectors.toList());
            if (usb.size() == 1 && !retiredUsb.contains(usb.get(0).id)) return usb.get(0);
        }
        return fallback(inputs);
    }

    Input next(List<Input> inputs, CameraAttachment camera, long now, boolean force) {
        observeAttachment(inputs, camera);
        if (accepted != null && accepted.kind != Kind.DEFAULT && !inputs.contains(accepted)) accepted = null;
        Input target = desired(inputs, camera);
        if (!force && target.equals(accepted)) return null;
        if (!force && target.equals(attempted) && now < nextRetry) return null;
        return target;
    }

    /** Legacy presence-only callers have no attribution evidence; prefer phone. */
    Input next(List<Input> inputs, boolean ignoredCameraPresent, long now, boolean force) {
        return next(inputs, (CameraAttachment) null, now, force);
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
