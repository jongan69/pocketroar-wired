import unittest
import hashlib
import tempfile
from pathlib import Path
from qualify_receiver import Track, parse_packet, qualify, capture_identity, capture_unchanged


def pkt(pts, flags="___", dts=None, size="10"):
    return {"pts_time": str(pts), "dts_time": str(pts if dts is None else dts),
            "flags": flags, "size": size}


def healthy():
    result = {"video": Track("h264"), "audio": Track("aac")}
    for kind in result:
        for i in range(61):
            result[kind].add(pkt(i / 30, "K__" if i == 0 else "___"))
    return result


class ReceiverTest(unittest.TestCase):
    def check(self, result, decoded=True):
        return qualify(result, 1.9, .25, .10, .25, decoded)

    def test_clean_monotonic_capture(self):
        t = healthy()
        self.assertEqual(self.check(t), [])
        self.assertEqual(t["video"].report()["packets_per_second"], 30)
        self.assertEqual(t["video"].report()["packets"], 61)

    def test_detects_missing_and_nonfinite(self):
        t = healthy()
        t["video"].add(pkt("NaN"))
        t["audio"].add(pkt(2.1, size="-1"))
        self.assertEqual(len(self.check(t)), 2)

    def test_rejects_duplicate_and_backward_timestamps(self):
        t = healthy()
        t["video"].add(pkt(2.0, dts=1.99))
        self.assertEqual(t["video"].nonincreasing_pts, 1)
        self.assertEqual(t["video"].nonincreasing_dts, 1)
        self.assertTrue(self.check(t))

    def test_fails_corruption_long_gap_and_incomplete_decode(self):
        t = healthy()
        t["audio"].add(pkt(2.5, "C__"))
        errors = self.check(t, False)
        self.assertTrue(any("corrupt" in e for e in errors))
        self.assertTrue(any("gap" in e for e in errors))
        self.assertTrue(any("decode" in e for e in errors))
        self.assertTrue(any("final timestamp offset" in e for e in errors))

    def test_keyframe_cannot_be_substituted_later(self):
        t = healthy()
        bad = Track("h264")
        bad.add(pkt(0))
        for i in range(1, 61):
            bad.add(pkt(i / 30, "K__" if i == 1 else "___"))
        t["video"] = bad
        self.assertTrue(any("first packet" in e for e in self.check(t)))

    def test_short_capture_is_not_evidence(self):
        t = healthy()
        t["video"] = Track("h264")
        t["video"].add(pkt(0, "K__"))
        self.assertTrue(any("duration" in e or "span" in e for e in self.check(t)))

    def test_requested_cadence_floor(self):
        t = healthy()
        self.assertEqual(qualify(t, 1.9, .25, .1, .25, True, 29, 29), [])
        self.assertEqual(len(qualify(t, 1.9, .25, .1, .25, True, 31, 31)), 2)

    def test_compact_side_data_and_extra_fields(self):
        self.assertEqual(parse_packet("stream_index=1|pts_time=1.234|size=53|flags=K__|")["pts_time"], "1.234")

    def test_strict_windows_reject_hidden_cadence_drop(self):
        tracks = {"video": Track("h264", window_seconds=1),
                  "audio": Track("aac", window_seconds=1)}
        # Same overall count/average as 30 fps, but a slow middle interval
        # compensated by rapid packets later. No individual gap over .25s.
        for second, count in ((0, 30), (1, 10), (2, 50)):
            for j in range(count):
                tracks["video"].add(pkt(second + j / count, "K__" if j == 0 else "___"))
        tracks["video"].add(pkt(3, "K__"))
        for i in range(91):
            tracks["audio"].add(pkt(i / 30))
        self.assertEqual(qualify(tracks, 3, .25, .10, .25, True, 29, 29), [])
        errors = qualify(tracks, 3, .25, .10, .25, True, 29, 29,
                         cadence_window_seconds=1)
        self.assertEqual(len(errors), 1)
        self.assertIn("video: complete-window", errors[0])
        self.assertEqual(tracks["video"].minimum_window_pps, 10)
        self.assertEqual(tracks["video"].complete_windows, 3)

    def test_window_cadence_positive_and_skipped_window(self):
        t = {"video": Track("h264", window_seconds=1),
             "audio": Track("aac", window_seconds=1)}
        for kind, track in t.items():
            for i in range(91):
                track.add(pkt(i / 30, "K__" if kind == "video" and i % 60 == 0 else "___"))
        self.assertEqual(qualify(t, 3, .25, .10, .25, True, 29, 29,
                                 max_keyframe_gap=2.1, cadence_window_seconds=1), [])
        sparse = Track("h264", window_seconds=1)
        sparse.add(pkt(0, "K__"))
        sparse.add(pkt(3, "K__"))
        self.assertEqual(sparse.complete_windows, 3)
        self.assertEqual(sparse.minimum_window_pps, 0)

    def test_keyframe_tail_is_required_and_not_just_prior_gaps(self):
        t = healthy()
        self.assertEqual(t["video"].max_keyframe_gap, 0)
        self.assertEqual(t["video"].keyframe_tail, 2)
        self.assertEqual(qualify(t, 1.9, .25, .10, .25, True, max_keyframe_gap=2.1), [])
        self.assertIn("keyframe gap including capture tail",
                      qualify(t, 1.9, .25, .10, .25, True, max_keyframe_gap=1.5)[0])

    def test_exact_capture_hash_and_identity_change(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "private.flv"
            content = b"synthetic fixture, not a real capture"
            path.write_bytes(content)
            identity, digest = capture_identity(path)
            self.assertEqual(digest, hashlib.sha256(content).hexdigest())
            self.assertEqual(identity[2], len(content))
            self.assertTrue(capture_unchanged(path, identity))
            path.write_bytes(b"different fixture")
            self.assertFalse(capture_unchanged(path, identity))
            replacement = Path(tmp) / "replacement.flv"
            replacement.write_bytes(content)
            replacement.replace(path)
            self.assertFalse(capture_unchanged(path, identity))
            path.unlink()
            self.assertFalse(capture_unchanged(path, identity))
            path.write_bytes(b"")
            with self.assertRaises(ValueError):
                capture_identity(path)

    def test_unrealistic_packet_clock_is_rejected_without_infinite_arithmetic(self):
        t = healthy()
        t["video"].add(pkt("1e308"))
        self.assertEqual(t["video"].missing, 1)
        self.assertTrue(self.check(t))
        wall_clock = Track("h264", window_seconds=1)
        wall_clock.add(pkt(1_800_000_000, "K__"))
        wall_clock.add(pkt(1_800_000_001))
        self.assertEqual(wall_clock.missing, 0)
        self.assertEqual(wall_clock.complete_windows, 1)

if __name__ == "__main__":
    unittest.main()
