"""Exercise the production recovery tick with a fake clock, USB bus and handler."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

JAVA = Path(__file__).resolve().parents[1] / "app/src/main/java/com/pocketroar/wired"


class BackgroundMicPollTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "requires JDK 17")
    def test_replacement_without_permission_or_audio_callback(self):
        # Use the actual branching and rescheduling code, not a copy of its decisions.
        source = (JAVA / "StreamSession.java").read_text(encoding="utf-8")
        start = source.index("    private void pollCameraRecovery(int g) {")
        end = source.index("\n    }", start) + len("\n    }")
        policies = ["CameraRecovery", "BackgroundRecoveryPolicy", "UsbCaptureTopology", "RecoveryMicrophoneRoute"]
        with tempfile.TemporaryDirectory() as tmp:
            fixture = Path(tmp) / "MicPoll.java"
            fixture.write_text(FIXTURE.replace("// POLL", source[start:end]), encoding="utf-8")
            subprocess.run(["javac", "-proc:none", "-encoding", "UTF-8", "-d", tmp, fixture,
                            *(JAVA / (p + ".java") for p in policies)], check=True, timeout=30)
            subprocess.run(["java", "-ea", "-cp", tmp, "com.pocketroar.wired.MicPoll"],
                           check=True, timeout=15)


FIXTURE = """
package com.pocketroar.wired;
import java.util.List;

public class MicPoll {
    final CameraRecovery.Identity first = new CameraRecovery.Identity("usb/1", 1, 77, 8);
    final CameraRecovery.Identity replacement = new CameraRecovery.Identity("usb/2", 2, 77, 8);
    final CameraRecovery cameraRecovery = new CameraRecovery(0);
    final RecoveryMicrophoneRoute route = new RecoveryMicrophoneRoute();
    final RecoveryMicrophoneRoute.Input phone = new RecoveryMicrophoneRoute.Input(10, RecoveryMicrophoneRoute.Kind.PHONE);
    final RecoveryMicrophoneRoute.Input usb = new RecoveryMicrophoneRoute.Input(20, RecoveryMicrophoneRoute.Kind.USB);
    CameraRecovery.Identity attached = first;
    boolean visible;
    int generation = 1, stages, posts, requests;
    Object engine = this, context = this, phoneFallbackCoordinator;
    enum State { PREVIEW, PUBLISHING }
    State state = State.PUBLISHING;
    static class android { static class os { static class SystemClock {
        static long now;
        static long elapsedRealtime() { return now; }
    }}}
    static class SessionDiagnostics { enum Event { RECOVERY_EXPIRED } }
    void event(SessionDiagnostics.Event e) { throw new AssertionError(e); }
    void reset(String s) { throw new AssertionError(s); }
    void put(String s) { throw new AssertionError(s); }
    void pollPhoneFallback(StableCameraCompositor b, CameraRecovery r, long t) { throw new AssertionError(); }
    class Handler {
        Runnable next;
        void postDelayed(Runnable task, long delay) {
            assert delay == CameraRecovery.POLL_MS;
            next = task;
            posts++;
        }
    }
    final Handler ui = new Handler();
    class StableCameraCompositor {
        enum Phase { SLATE }
        Phase presented() { return Phase.SLATE; }
        boolean candidatePending() { return false; }
        boolean warmUsb(Object context, CameraRecovery.Identity id, long timeout) { stages++; return true; }
    }
    final StableCameraCompositor cameraBridge = new StableCameraCompositor();
    class Bus {
        CameraRecovery.Identity soleCamera(Object context) { return attached; }
        boolean hasPermission(Object context, CameraRecovery.Identity id) { return false; }
        String inspect(Object context) { return ""; }
    }
    final Bus UsbCameraSource = new Bus();
    void refreshRecoveryMicrophone(boolean force) {
        var devices = List.of(new UsbCaptureTopology.Device(attached, true, true));
        var witness = RecoveryMicrophoneRoute.attachedCamera(cameraRecovery,
            id -> UsbCaptureTopology.presented(devices, id));
        long now = android.os.SystemClock.now;
        var target = route.next(List.of(phone, usb), witness, now, force);
        if (target != null) { requests++; route.applied(target, true, now); }
    }
    // POLL
    public static void main(String[] args) { new MicPoll().run(); }
    void run() {
        cameraRecovery.beginAttempt(first, 0);
        android.os.SystemClock.now = 100;
        assert cameraRecovery.presented(first, 100);
        refreshRecoveryMicrophone(true);
        android.os.SystemClock.now = 200;
        assert cameraRecovery.cameraLost(true, 200);
        refreshRecoveryMicrophone(true);
        assert route.accepted().equals(usb);  // Video stall only.
        attached = replacement;  // Old audio port still listed, no callback.
        requests = 0;
        android.os.SystemClock.now = 2200;
        pollCameraRecovery(generation);
        assert posts == 1 && stages == 0;
        assert phone.equals(route.accepted()) : "stale USB preference during permission wait";
        android.os.SystemClock.now += CameraRecovery.POLL_MS;
        ui.next.run();
        assert posts == 2 && stages == 0 && requests == 1;
        assert cameraRecovery.holdDeadline() == 200 + CameraRecovery.MAX_HOLD_MS;
        visible = true;
        android.os.SystemClock.now += CameraRecovery.POLL_MS;
        ui.next.run();
        assert posts == 3 && stages == 1;
        generation++;
        ui.next.run();
        assert posts == 3 && stages == 1;
    }
}
"""
