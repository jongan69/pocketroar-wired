import pathlib
import tempfile
import unittest
from unittest.mock import patch
from subprocess import CompletedProcess
from run_private_adb_lab import commands, instrumentation_passed, metric_lines, sender_gate, run, PROFILES, home_gate, HOME_PHASES

class PrivateAdbLabTests(unittest.TestCase):
    def test_every_profile_is_loopback_and_exact_single_test(self):
        for profile in PROFILES:
            with self.subTest(profile=profile):
                base, receiver, relay, instrument, qualify, timeout, samples = commands("adb", "serial", profile, pathlib.Path("/tmp/test.flv"))
                self.assertEqual(base, ["adb", "-s", "serial"])
                self.assertIn("rtmp://127.0.0.1:19356/live/wired-test", receiver)
                self.assertIn("127.0.0.1", relay)
                self.assertIn("lab_loopback_required", instrument)
                self.assertEqual(instrument.count("class"), 1)
                self.assertIn("--minimum-seconds", qualify)
                self.assertGreater(timeout, 0)
    def test_raw_status_distinguishes_failure_and_exact_single_test(self):
        self.assertTrue(instrumentation_passed("OK (1 test)", 0))
        self.assertFalse(instrumentation_passed("OK (2 tests)", 0))
        self.assertFalse(instrumentation_passed("OK (1 test)\nFAILURES!!!", 0))
        self.assertFalse(instrumentation_passed("OK (1 test)", 1))
        self.assertEqual(metric_lines("random LAB_ABR,1\nINSTRUMENTATION_STATUS: lab_metric=LAB_ABR,2,3"), "LAB_ABR,2,3")
    def test_quality_gate_not_just_instrumentation_success(self):
        evidence = dict(samples=210, video_packets_dropped=0, audio_packets_dropped=0,
            peak_queue_bytes=300_000, end_queue_bytes=0, end_requested_fps=30)
        self.assertEqual(sender_gate(evidence, 210, "adaptive-endurance"), [])
        self.assertTrue(sender_gate({**evidence, "audio_packets_dropped": 1}, 210, "adaptive-endurance"))
        self.assertTrue(sender_gate({**evidence, "end_requested_fps": 20}, 210, "adaptive-endurance"))
        self.assertTrue(sender_gate(evidence, 66, "adaptive-moving"))
    def test_home_plan_targets_only_one_private_receiver_and_actual_lifecycle(self):
        _, receiver, relay, instrument, qualify, _, _ = commands("adb", "serial", "home", pathlib.Path("/tmp/test.flv"))
        self.assertIn("-flush_packets", receiver)
        self.assertIn("100:8000", relay)
        self.assertIn("foreground_home_lab", instrument)
        self.assertIn("com.pocketroar.wired.ForegroundContinuityDeviceTest#homeAndActivityRecreationKeepOnePrivatePublisherUntilStop", instrument)
        self.assertIn("--min-video-pps", qualify)
    def test_home_gate_requires_real_receiver_growth_and_all_phases(self):
        def raw(times):
            return "\n".join("INSTRUMENTATION_STATUS: home_phase="+name+","+str(ts) for name,ts in zip(HOME_PHASES,times))
        ok=raw([1000,2000,14000,18000,22000,26000,30000])
        resumed=[(i,40_000+i*2048) for i in range(3)]
        samples=[(i,10_000+i*2048) for i in range(11)]
        self.assertTrue(home_gate(ok,samples,resumed)["pass"])
        self.assertFalse(home_gate(ok,[(i,10_000) for i in range(11)],resumed)["pass"])
        self.assertFalse(home_gate(ok,[(i,0 if i<10 else 30_000) for i in range(11)],resumed)["pass"])
        self.assertFalse(home_gate(ok,[(i,10_000+i*2048) for i in range(5)],resumed)["pass"])
        self.assertFalse(home_gate(ok,[(i,10_000+i*2048) for i in range(6)],resumed)["pass"])
        self.assertFalse(home_gate(raw([1000,2000,13999,18000,22000,26000,30000]),samples,resumed)["pass"])
        self.assertFalse(home_gate(raw([1000,2000,14000,18000,22000]),samples,resumed)["pass"])
        self.assertFalse(home_gate(ok+"\nINSTRUMENTATION_STATUS: home_phase=explicit-stop,31000",samples,resumed)["pass"])
        self.assertFalse(home_gate("OK (1 test)",samples,resumed)["pass"])
        self.assertFalse(home_gate(ok,samples,[(0,30_000),(1,30_000)])["pass"])
    def test_running_app_is_not_force_stopped(self):
        with tempfile.TemporaryDirectory() as tmp, patch("run_private_adb_lab.adb_call") as adb, patch("run_private_adb_lab.subprocess.Popen") as popen:
            adb.side_effect = [CompletedProcess([], 0, "device\n", ""), CompletedProcess([], 0, "1234\n", "")]
            result = run("adb", "serial", "quick", pathlib.Path(tmp))
            self.assertFalse(result["pass"])
            self.assertEqual(adb.call_count, 2)
            popen.assert_not_called()
    def test_existing_tunnel_is_not_removed(self):
        with tempfile.TemporaryDirectory() as tmp, patch("run_private_adb_lab.adb_call") as adb, patch("run_private_adb_lab.subprocess.Popen") as popen:
            adb.side_effect = [CompletedProcess([], 0, "device\n", ""), CompletedProcess([], 1, "", ""), CompletedProcess([], 0, "serial tcp:19355 tcp:19355\n", "")]
            result = run("adb", "serial", "quick", pathlib.Path(tmp))
            self.assertFalse(result["pass"])
            self.assertEqual(adb.call_count, 3)
            popen.assert_not_called()
    def test_own_mapping_removed_after_receiver_failure(self):
        with tempfile.TemporaryDirectory() as tmp, patch("run_private_adb_lab.adb_call") as adb, patch("run_private_adb_lab.subprocess.Popen", side_effect=OSError("fixture")):
            adb.side_effect = [CompletedProcess([], 0, "device\n", ""), CompletedProcess([], 1, "", ""),
                CompletedProcess([], 0, "", ""), CompletedProcess([], 0, "", ""), CompletedProcess([], 0, "", "")]
            result = run("adb", "serial", "quick", pathlib.Path(tmp))
            self.assertFalse(result["pass"])
            self.assertEqual(adb.call_args_list[-1].args[1:], ("reverse", "--remove", "tcp:19355"))

if __name__ == "__main__":
    unittest.main()
