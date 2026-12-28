#!/usr/bin/env python3
"""Run existing synthetic Android instrumentation against a private host receiver.

No provider keys, camera, real microphone, Wi-Fi settings or public publish.
Requires explicit device and preinstalled matching debug/test APKs.
"""
import argparse
import json
import subprocess
import sys
import time
from pathlib import Path

from summarize_private_bench import sender_summary
from qualify_normal_abr import qualify_normal

TOOLS = Path(__file__).resolve().parent
APP = "com.pocketroar.wired"
RUNNER = APP + ".test/androidx.test.runner.AndroidJUnitRunner"
PORT = "tcp:19355"
PROFILES = {
    "quick": ("prefillAndOnePressStartAfterFrame", 35, .5, .25, [], 0),
    "home": ("homeAndActivityRecreationKeepOnePrivatePublisherUntilStop", 110, 20., .50, ["100:8000"], 0),
    "normal-adaptive": ("normalPolicyDownshiftsAndRecoversWithoutReplacingPublisher", 180, 100., .50, ["18:8000", "32:2400", "75:8000"], 0),
    "fixed-moving": ("fixedConstrainedMovingScene", 120, 50, 1., [], 66),
    "adaptive-moving": ("adaptiveConstrainedMovingScene", 120, 50, 1., [], 66),
    "adaptive-endurance": ("adaptiveVariableLinkEndurance", 270, 190, 1.,
        ["15:8000", "25:1300", "35:8000", "2:0", "30:1300", "20:8000", "35:1300"], 210),
    "disconnect": ("privateIngestDisconnectStops", 80, 4, 1., [], 0),
}


def commands(adb, serial, profile, capture):
    method, timeout, seconds, gap, phases, samples = PROFILES[profile]
    base = [adb, "-s", serial]
    receiver = ["ffmpeg", "-nostdin", "-v", "warning", "-listen", "1", "-timeout", "60",
        "-i", "rtmp://127.0.0.1:19356/live/wired-test", "-map", "0:v:0", "-map", "0:a:0",
        "-c", "copy", "-n", str(capture)]
    if profile == "home":
        receiver[-2:-2] = ["-flush_packets", "1"]
    relay = [sys.executable, str(TOOLS / "private_rtmp_shaper.py"), "--bind", "127.0.0.1",
        "--port", "19355", "--receiver-port", "19356"]
    if profile == "quick":
        relay += ["--phase", "60:8000"]
    if profile == "disconnect":
        relay += ["--phase", "60:8000", "--disconnect-after", "12"]
    for phase in phases:
        relay += ["--phase", phase]
    instrument = base + ["shell", "am", "instrument", "-w", "-r", "-e",
        "lab_loopback_required", "true"]
    test_class = ".LabQuickstartDeviceTest"
    if profile == "home":
        instrument += ["-e", "foreground_home_lab", "true"]
        test_class = ".ForegroundContinuityDeviceTest"
    if profile == "normal-adaptive":
        instrument += ["-e", "normal_abr_lab", "true"]
        test_class = ".NormalAdaptivePrivateDeviceTest"
    instrument += ["-e", "class", APP + test_class + "#" + method, RUNNER]
    qualify = [sys.executable, str(TOOLS / "qualify_receiver.py"), str(capture),
        "--minimum-seconds", str(seconds), "--video-gap", str(gap), "--audio-gap", ".1",
        "--av-offset", ".25", "--min-audio-pps", "45"]
    if profile in ("home", "normal-adaptive"):
        qualify += ["--min-video-pps", "18"]
    return base, receiver, relay, instrument, qualify, timeout, samples


HOME_PHASES = ("before-home", "background-start", "background-end", "resumed", "recreated", "stop-requested", "explicit-stop")


def home_phases(raw):
    prefix = "INSTRUMENTATION_STATUS: home_phase="
    result = []
    for line in raw.splitlines():
        if line.startswith(prefix):
            # While polling, adb can be between writes. Ignore incomplete lines;
            # final exact phase checks will still reject missing or duplicate marks.
            try:
                phase, elapsed = line[len(prefix):].split(",", 1)
                result.append((phase, int(elapsed)))
            except ValueError:
                continue
    return result


def home_gate(raw, background_samples, resumed_samples):
    """Require device lifecycle markers AND actual in-background receiver output growth."""
    phases = home_phases(raw)
    report = {"phases": [name for name, _ in phases], "background_samples": len(background_samples)}
    failures = []
    if tuple(name for name, _ in phases) != HOME_PHASES:
        failures.append("exact visible/background/resume/recreate/stop lifecycle markers absent")
    else:
        times = dict(phases)
        elapsed = times["background-end"] - times["background-start"]
        report["background_duration_ms"] = elapsed
        if elapsed < 12_000 or any(y <= x for (_, x), (_, y) in zip(phases, phases[1:])):
            failures.append("device did not prove full background duration and monotonically ordered lifecycle")
    if len(background_samples) < 6:
        failures.append("insufficient host receiver samples during observed background")
    else:
        start, end = background_samples[0], background_samples[-1]
        report["receiver_background_observed_seconds"] = round(end[0] - start[0], 3)
        report["receiver_background_file_growth_bytes"] = end[1] - start[1]
        increases = sum(y[1] > x[1] for x, y in zip(background_samples, background_samples[1:]))
        report["receiver_background_growth_intervals"] = increases
        if (end[0] - start[0] < 6 or end[1] - start[1] < 4096 or increases < 3
                or any(y[1] < x[1] for x, y in zip(background_samples, background_samples[1:]))):
            failures.append("receiver did not demonstrate sustained file growth during background")
    report["receiver_recreated_samples"] = len(resumed_samples)
    # Independently observe media after Activity recreation, before explicit Stop.
    if len(resumed_samples) < 2 or resumed_samples[-1][1] <= resumed_samples[0][1]:
        failures.append("receiver file did not grow after Activity recreation before Stop")
    report["failures"] = failures
    report["pass"] = not failures
    return report


def run_home_instrumentation(instrument, instrument_log, output, timeout):
    """Sample the *real* receiving FLV during the independently reported Home interval."""
    samples = []
    resumed_samples = []
    deadline = time.monotonic() + timeout
    with subprocess.Popen(instrument, stdout=instrument_log, stderr=subprocess.STDOUT) as tested:
        try:
            while tested.poll() is None:
                now = time.monotonic()
                if now >= deadline:
                    raise subprocess.TimeoutExpired(instrument, timeout)
                raw = (output / "instrumentation.log").read_text(errors="replace")
                names = [name for name, _ in home_phases(raw)]
                capture = output / "capture.flv"
                size = capture.stat().st_size if capture.is_file() else 0
                if "background-start" in names and "background-end" not in names:
                    samples.append((now, size))
                if "recreated" in names and "stop-requested" not in names:
                    resumed_samples.append((now, size))
                time.sleep(.5)
            return tested.returncode, samples, resumed_samples
        finally:
            stop(tested)


def metric_lines(raw):
    prefix = "INSTRUMENTATION_STATUS: lab_metric="
    return "\n".join(line[len(prefix):] for line in raw.splitlines() if line.startswith(prefix))


def instrumentation_passed(raw, returncode):
    return returncode == 0 and "OK (1 test)" in raw and not any(
        marker in raw for marker in ("FAILURES!!!", "INSTRUMENTATION_FAILED", "INSTRUMENTATION_ABORTED"))


def sender_gate(summary, samples, profile):
    failures = []
    if summary["samples"] != samples:
        failures.append("expected exact sender sample count")
    if profile.startswith("adaptive"):
        if summary["video_packets_dropped"] or summary["audio_packets_dropped"]:
            failures.append("encoded sender packet drops")
        if summary["peak_queue_bytes"] > 1_048_576 or summary["end_queue_bytes"] > 32_768:
            failures.append("sender backlog exceeds predeclared bounds")
        if profile == "adaptive-endurance" and summary["end_requested_fps"] != 30:
            failures.append("raw-frame cadence did not recover to 30 fps")
    return failures


def adb_call(base, *args):
    return subprocess.run(base + list(args), capture_output=True, text=True, timeout=15)


def wait_ready(child, logfile, marker=None):
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        if child.poll() is not None:
            raise RuntimeError("private receiver/relay exited before test")
        if marker is None:
            time.sleep(.5)
            return
        if marker in logfile.read_text(errors="replace"):
            return
        time.sleep(.05)
    raise RuntimeError("private relay was not ready")


def stop(child):
    if child is not None and child.poll() is None:
        child.terminate()
        try:
            child.wait(5)
        except subprocess.TimeoutExpired:
            child.kill()
            child.wait(5)


def run(adb, serial, profile, output):
    base, receiver, relay, instrument, qualify, timeout, samples = commands(
        adb, serial, profile, output / "capture.flv")
    result = {"profile": profile, "kind": "synthetic private hardware encoder",
        "limitations": "Does not exercise USB camera or microphone, cellular, physical hot swap or provider playback.",
        "failures": [], "pass": False}
    mapped = False
    receiver_child = relay_child = None
    try:
        if adb_call(base, "get-state").stdout.strip() != "device":
            raise RuntimeError("explicit Android device is unavailable or unauthorized")
        # Do not interrupt a currently running app or replace another reverse mapping.
        pid = adb_call(base, "shell", "pidof", APP)
        if pid.returncode not in (0, 1) or pid.stdout.strip():
            raise RuntimeError("app already running or unable to check; stop/close it normally first")
        reverse = adb_call(base, "reverse", "--list")
        if reverse.returncode or any(PORT in line.split() for line in reverse.stdout.splitlines()):
            raise RuntimeError("reverse port already in use or unavailable; do not replace")
        if adb_call(base, "reverse", "--no-rebind", PORT, PORT).returncode:
            raise RuntimeError("unable to establish own loopback tunnel")
        mapped = True
        with (output / "receiver.log").open("w") as receiver_log, (output / "relay.log").open("w") as relay_log:
            receiver_child = subprocess.Popen(receiver, stdout=receiver_log, stderr=subprocess.STDOUT)
            wait_ready(receiver_child, output / "receiver.log")
            relay_child = subprocess.Popen(relay, stdout=relay_log, stderr=subprocess.STDOUT)
            wait_ready(relay_child, output / "relay.log", "relay ready")
            with (output / "instrumentation.log").open("w") as instrument_log:
                if profile == "home":
                    returncode, home_samples, resumed_samples = run_home_instrumentation(instrument, instrument_log, output, timeout)
                else:
                    tested = subprocess.run(instrument, stdout=instrument_log, stderr=subprocess.STDOUT, timeout=timeout)
                    returncode = tested.returncode
            raw = (output / "instrumentation.log").read_text(errors="replace")
            result["instrumentation_pass"] = instrumentation_passed(raw, returncode)
            if profile == "home":
                result["home"] = home_gate(raw, home_samples, resumed_samples)
                result["failures"].extend(result["home"]["failures"])
            if not result["instrumentation_pass"]:
                raise RuntimeError("exact instrumentation test did not pass")
            if samples:
                result["sender"] = sender_summary(metric_lines(raw))
                result["failures"].extend(sender_gate(result["sender"], samples, profile))
            if profile == "disconnect" and "intentional_disconnect" not in (output / "relay.log").read_text(errors="replace"):
                result["failures"].append("relay did not execute intentional disconnect")
            try:
                result["receiver_exit_code"] = receiver_child.wait(15)
            except subprocess.TimeoutExpired:
                raise RuntimeError("receiver did not finish after app stopped")
            if profile == "normal-adaptive":
                try:
                    relay_child.wait(5)
                except subprocess.TimeoutExpired:
                    raise RuntimeError("single private relay did not finish after Stop")
                result["normal_adaptive"] = qualify_normal(raw, (output / "relay.log").read_text(errors="replace"))
                result["failures"].extend(result["normal_adaptive"]["failures"])
        evidence = subprocess.run(qualify, capture_output=True, text=True, timeout=120)
        result["receiver"] = json.loads(evidence.stdout)
        if evidence.returncode or not result["receiver"].get("pass"):
            result["failures"].append("receiver qualification failed")
    except (OSError, RuntimeError, ValueError, subprocess.TimeoutExpired) as exc:
        result["failures"].append(str(exc))
    finally:
        stop(relay_child)
        stop(receiver_child)
        if mapped:
            try:
                removed = adb_call(base, "reverse", "--remove", PORT)
                if removed.returncode:
                    result["failures"].append("own ADB tunnel removal failed")
            except (OSError, subprocess.TimeoutExpired):
                result["failures"].append("own ADB tunnel removal failed")
        result["pass"] = not result["failures"] and result.get("receiver", {}).get("pass", False)
        (output / "report.json").write_text(json.dumps(result, indent=2) + "\n")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--profile", choices=PROFILES, required=True)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--plan", action="store_true", help="Print exact commands; no device or file actions")
    args = parser.parse_args()
    output = args.output.resolve()
    if args.plan:
        print(json.dumps(commands(args.adb, args.serial, args.profile, output / "capture.flv"), indent=2))
        return 0
    output.mkdir(mode=0o700, parents=False, exist_ok=False)
    result = run(args.adb, args.serial, args.profile, output)
    print(json.dumps(result, indent=2))
    return int(not result["pass"])


if __name__ == "__main__":
    raise SystemExit(main())
