#!/usr/bin/env python3
"""Private host-only transport qualification: generated pixels + silence, no devices/providers."""
import json
from pathlib import Path
import subprocess
import tempfile
from run_private_adb_lab import commands, wait_ready, stop


def main():
    with tempfile.TemporaryDirectory(prefix="wired-ci-receiver-") as tmp:
        output = Path(tmp)
        _, receiver, relay, _, qualify, _, _ = commands(
            "adb-unused", "synthetic-only", "quick", output / "capture.flv")
        receiver_child = relay_child = None
        try:
            with (output / "receiver.log").open("w") as receiver_log, (output / "relay.log").open("w") as relay_log:
                receiver_child = subprocess.Popen(receiver, stdout=receiver_log, stderr=subprocess.STDOUT)
                wait_ready(receiver_child, output / "receiver.log")
                relay_child = subprocess.Popen(relay, stdout=relay_log, stderr=subprocess.STDOUT)
                wait_ready(relay_child, output / "relay.log", "relay ready")
                subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-re", "-f", "lavfi",
                    "-i", "testsrc2=size=1280x720:rate=30", "-f", "lavfi", "-i",
                    "anullsrc=r=48000:cl=stereo", "-t", "3", "-c:v", "libx264",
                    "-preset", "ultrafast", "-tune", "zerolatency", "-pix_fmt", "yuv420p",
                    "-b:v", "2M", "-maxrate", "2M", "-bufsize", "4M", "-g", "60",
                    "-c:a", "aac", "-b:a", "128k", "-f", "flv",
                    "rtmp://127.0.0.1:19355/live/wired-test"], check=True, timeout=30)
                if receiver_child.wait(15) or relay_child.wait(10):
                    raise RuntimeError("Private receiver or relay returned a nonzero result")
            # Require actual three-second transport evidence, not merely a successful process.
            qualify[qualify.index("--minimum-seconds") + 1] = "2.5"
            qualify += ["--min-video-pps", "29"]
            result = subprocess.run(qualify, capture_output=True, text=True, timeout=60)
            print(result.stdout, end="")
            if result.returncode or not json.loads(result.stdout).get("pass"):
                raise RuntimeError("Private receiver failed predeclared cadence/decode gates")
            print("PASS host-only synthetic RTMP transport and complete H.264/AAC decode")
            return 0
        finally:
            stop(relay_child)
            stop(receiver_child)


if __name__ == "__main__":
    raise SystemExit(main())
