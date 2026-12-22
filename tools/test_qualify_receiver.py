import unittest
from qualify_receiver import Track, parse_packet, qualify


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

if __name__ == "__main__":
    unittest.main()
