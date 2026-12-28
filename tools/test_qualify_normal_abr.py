import unittest
from qualify_normal_abr import qualify_normal, PREFIX
from run_private_adb_lab import commands
from pathlib import Path

class NormalAdaptiveTests(unittest.TestCase):
    def rows(self):
        # Deliberately synthetic unit fixture ONLY, never an actual device report.
        rows=[]
        for i in range(110):
            t=(i+1)*1000
            target=3_500_000 if i<20 else 2_600_000 if i<70 else 2_860_000 if i<90 else 3_146_000
            queue=140_000 if 16<=i<=20 else 0
            wire=target+128_000
            rows.append([t,t-200,target,queue,wire,(i+1)*30,(i+1)*47,0,0,30,128_000])
        return rows
    def raw(self,rows):return "\n".join(PREFIX+",".join(map(str,r)) for r in rows)
    def relay(self):return "0.000,phase=0,kbps=8000,bytes_forwarded=0\n18.005,phase=1,kbps=2400,bytes_forwarded=70000\n50.001,phase=2,kbps=8000,bytes_forwarded=120000\nfinished,bytes_forwarded=700000"
    def test_nominal(self):self.assertTrue(qualify_normal(self.raw(self.rows()),self.relay())["pass"])
    def test_bad_runs_cannot_pass(self):
        for mutation in (
            lambda p:p.__setitem__(20,[*p[20][:2],2_500_000,*p[20][3:]]),
            lambda p:p[60].__setitem__(9,24),
            lambda p:p[60].__setitem__(10,96_000),
            lambda p:p[-1].__setitem__(8,1),
            lambda p:p[70].__setitem__(2,3_600_000),
            lambda p:p.__delitem__(slice(10,15)),
            lambda p:[r.__setitem__(3,0) for r in p],
            lambda p:[r.__setitem__(4,1000) for r in p],
        ):
            rows=self.rows();mutation(rows)
            self.assertFalse(qualify_normal(self.raw(rows),self.relay())["pass"])
        self.assertFalse(qualify_normal(self.raw(self.rows()),self.relay().replace("kbps=2400","kbps=8000"))["pass"])
        self.assertFalse(qualify_normal("OK (1 test)",self.relay())["pass"])
    def test_only_private_normal_controller_profile(self):
        _,receiver,relay,instrument,qualify,_,_=commands("adb","test","normal-adaptive",Path("/tmp/t.flv"))
        self.assertIn("rtmp://127.0.0.1:19356/live/wired-test",receiver)
        self.assertIn("32:2400",relay)
        self.assertIn("normal_abr_lab",instrument)
        self.assertIn("com.pocketroar.wired.NormalAdaptivePrivateDeviceTest#normalPolicyDownshiftsAndRecoversWithoutReplacingPublisher",instrument)
        self.assertNotIn("LabQuickstartDeviceTest",instrument)
        self.assertIn("--min-video-pps",qualify)

if __name__=="__main__":unittest.main()
