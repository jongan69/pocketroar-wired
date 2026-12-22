import unittest
from summarize_private_bench import sender_summary, packet_summary

class BenchSummaryTest(unittest.TestCase):
    def test_counters(self):
        out=sender_summary('test LAB_ABR,1000,3500000,128,12,0,0,30\nLAB_ABR,2000,800000,0,22,1,0,10')
        self.assertEqual(out['peak_queue_bytes'],128)
        self.assertEqual(out['end_queue_bytes'],0)
        self.assertEqual(out['min_requested_fps'],10)
        self.assertEqual(out['video_packets_dropped'],1)
    def test_rejects_session_reset(self):
        with self.assertRaises(ValueError): sender_summary('LAB_ABR,1000,1,1,1,1,1,30\nLAB_ABR,900,1,1,1,1,1,30')
    def test_packet_gaps(self):
        data={'streams':[{'index':0,'codec_type':'video','codec_name':'h264'}], 'packets':[{'stream_index':0,'pts_time':'0.0','dts_time':'0.0'},{'stream_index':0,'pts_time':'0.033','dts_time':'0.033'},{'stream_index':0,'pts_time':'0.133','dts_time':'0.033'}]}
        s=packet_summary(data)['streams'][0]
        self.assertEqual(s['pts_max_gap_s'],.1)
        self.assertEqual(s['dts_nonincreasing'],1)
if __name__=='__main__': unittest.main()
