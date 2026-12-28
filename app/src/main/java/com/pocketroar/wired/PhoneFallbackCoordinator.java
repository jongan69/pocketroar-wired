package com.pocketroar.wired;

import java.util.Objects;

/**
 * Session-confined decision machine. It never opens a camera, modifies audio,
 * starts a permission prompt, or owns the encoder. One candidate at a time.
 * Retirement must be acknowledged by the compositor after its input is closed.
 */
final class PhoneFallbackCoordinator {
    enum Source { PHONE, USB }
    enum Action { NONE, START_PHONE, START_USB, RETIRE_INPUT, STOP_RECOVERY }
    enum State { SLATE, STARTING, PRESENTED, RETIRING, CLOSED }
    record Environment(boolean publishing, boolean phoneOpenAuthorized, boolean cameraPermission,
        boolean cameraForegroundType, boolean phoneBackAvailable, CameraRecovery.Identity usb,
        boolean usbPermission) {}
    record Decision(Action action, long epoch, Source source, CameraRecovery.Identity usb, long timeoutMs) {
        static Decision none() { return new Decision(Action.NONE, 0, null, null, 0); }
    }
    private final boolean consent;
    private final long deadline;
    private State state = State.SLATE;
    private Source current;
    private CameraRecovery.Identity attachment;
    private long epoch, attemptDeadline, nextUsb, nextPhone;
    private boolean expired;

    PhoneFallbackCoordinator(boolean consent, long now, long deadline) { this(consent,now,deadline,0); }
    PhoneFallbackCoordinator(boolean consent, long now, long deadline,long previousEpoch) {
        if (previousEpoch < 0 || previousEpoch > Long.MAX_VALUE-1_000_000 || now < 0 || deadline <= now || deadline - now > CameraRecovery.MAX_HOLD_MS)
            throw new IllegalArgumentException("Bounded active recovery window required");
        this.consent = consent;
        this.deadline = deadline;
        this.epoch = previousEpoch;
    }
    State state() { return state; }
    Source source() { return current; }
    long epoch() { return epoch; }

    Decision tick(Environment env, long now) {
        Objects.requireNonNull(env);
        if (state == State.CLOSED) return Decision.none();
        if (expired || !env.publishing || now >= deadline) {
            expired = true;
            if (state == State.RETIRING) {
                // Teardown failed to acknowledge. Stop recovery, never stage a new input.
                state = State.CLOSED;
                return new Decision(Action.STOP_RECOVERY, ++epoch, current, attachment, 0);
            }
            if (state == State.STARTING || state == State.PRESENTED) return retire();
            state = State.CLOSED;
            return new Decision(Action.STOP_RECOVERY, ++epoch, null, null, 0);
        }
        if (state == State.RETIRING) return Decision.none();

        boolean usbEligible = env.usb != null && env.usbPermission && now >= nextUsb;
        boolean phonePermitted = consent && env.cameraPermission && env.cameraForegroundType && env.phoneBackAvailable;
        boolean mayOpenPhone = PhoneFallbackPolicy.afterWiredLoss(consent,true,true,env.publishing,
            env.phoneOpenAuthorized,env.cameraPermission,env.phoneBackAvailable,now>=deadline)
            == PhoneFallbackPolicy.Decision.PHONE_BACK && env.cameraForegroundType && now >= nextPhone;
        if (state == State.STARTING || state == State.PRESENTED) {
            if (state == State.STARTING && now >= attemptDeadline) return retireWithCooldown(now);
            if (current == Source.PHONE && (!phonePermitted || usbEligible)) return retireWithCooldown(now);
            if (current == Source.USB && (!env.usbPermission || !Objects.equals(attachment, env.usb)))
                return retireWithCooldown(now);
            return Decision.none();
        }
        long remaining = deadline - now;
        if (remaining < 1000) return Decision.none();
        if (usbEligible) return start(Source.USB, env.usb, now);
        if (mayOpenPhone) return start(Source.PHONE, null, now);
        return Decision.none();
    }

    private Decision start(Source source, CameraRecovery.Identity id, long now) {
        current = source;
        attachment = id;
        long timeout = Math.min(CameraRecovery.ATTEMPT_MS, deadline - now);
        attemptDeadline = now + timeout;
        state = State.STARTING;
        return new Decision(source == Source.USB ? Action.START_USB : Action.START_PHONE,
            ++epoch, source, id, timeout);
    }

    /** Adapter calls only after current attempt's real frames were latched and output swap succeeded. */
    boolean presented(long token, Source source, CameraRecovery.Identity id, long now) {
        if (state != State.STARTING || token != epoch || source != current
            || !Objects.equals(id, attachment) || now >= attemptDeadline || now >= deadline) return false;
        state = State.PRESENTED;
        return true;
    }

    Decision failed(long token, long now) {
        if (state != State.STARTING && state != State.PRESENTED || token != epoch) return Decision.none();
        return retireWithCooldown(now);
    }
    private Decision retireWithCooldown(long now) {
        if (current == Source.USB) nextUsb = now + CameraRecovery.COOLDOWN_MS;
        else nextPhone = now + CameraRecovery.COOLDOWN_MS;
        return retire();
    }
    private Decision retire() {
        state = State.RETIRING;
        return new Decision(Action.RETIRE_INPUT, epoch, current, attachment, 0);
    }
    /** Requires real queue/camera retirement, not just a posted stop request. */
    boolean retired(long token, long now) {
        if (state != State.RETIRING || token != epoch) return false;
        current = null;
        attachment = null;
        state = State.SLATE;
        return true;
    }
    Decision cancel() {
        if (state == State.CLOSED) return Decision.none();
        expired = true;
        if (state == State.RETIRING) return Decision.none();
        if (state == State.STARTING || state == State.PRESENTED) return retire();
        state = State.CLOSED;
        return new Decision(Action.STOP_RECOVERY, ++epoch, null, null, 0);
    }
}
