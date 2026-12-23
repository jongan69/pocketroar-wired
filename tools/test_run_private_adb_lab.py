import pathlib
import tempfile
import unittest
from unittest.mock import patch
from subprocess import CompletedProcess
from run_private_adb_lab import commands, instrumentation_passed, metric_lines, sender_gate, run, PROFILES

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
