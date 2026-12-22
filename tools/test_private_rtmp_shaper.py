import argparse
import unittest
from private_rtmp_shaper import parse_phase, phase_at


class PhaseTests(unittest.TestCase):
    def test_phase_boundaries_and_recovery(self):
        phases=[(10,8000),(2,0),(25,1300)]
        self.assertEqual(phase_at(0,phases,8000),(0,8000))
        self.assertEqual(phase_at(10,phases,8000),(1,0))
        self.assertEqual(phase_at(11.999,phases,8000),(1,0))
        self.assertEqual(phase_at(12,phases,8000),(2,1300))
        self.assertEqual(phase_at(37,phases,8000),(3,8000))

    def test_invalid_phase_rejected(self):
        for value in ('0:100','301:100','1:-1','1:100001','bad','1:2:3'):
            with self.subTest(value=value), self.assertRaises(argparse.ArgumentTypeError):
                parse_phase(value)


if __name__=='__main__':
    unittest.main()
