#!/usr/bin/env python3
"""Local, bounded-memory receiver qualification for PocketRoar H.264/AAC captures."""
import argparse
import json
import math
import subprocess
import tempfile
from dataclasses import dataclass
from pathlib import Path


@dataclass
class Track:
    codec: str
    count: int = 0
    missing: int = 0
    invalid: int = 0
    nonincreasing_pts: int = 0
    nonincreasing_dts: int = 0
    max_pts_gap: float = 0.0
    max_dts_gap: float = 0.0
    first_pts: float | None = None
    last_pts: float | None = None
    last_dts: float | None = None
    first_keyframe: bool = False
    last_keyframe: float | None = None
    max_keyframe_gap: float = 0.0
    bytes: int = 0

    def add(self, packet: dict) -> None:
        is_first = self.count == 0
        self.count += 1
        try:
            pts, dts = float(packet["pts_time"]), float(packet["dts_time"])
            size = int(packet["size"])
            if not math.isfinite(pts) or not math.isfinite(dts) or size <= 0:
                raise ValueError()
        except (KeyError, ValueError, TypeError, OverflowError):
            self.missing += 1
            return
        self.bytes += size
        flags = packet.get("flags", "")
        if "C" in flags or "D" in flags or not flags:
            self.invalid += 1
        if self.first_pts is None:
            self.first_pts = pts
        if self.last_pts is not None:
            gap = pts - self.last_pts
            self.max_pts_gap = max(self.max_pts_gap, gap)
            self.nonincreasing_pts += gap <= 0
        if self.last_dts is not None:
            gap = dts - self.last_dts
            self.max_dts_gap = max(self.max_dts_gap, gap)
            self.nonincreasing_dts += gap <= 0
        self.last_pts, self.last_dts = pts, dts
        if "K" in flags:
            self.first_keyframe |= is_first
            if self.last_keyframe is not None:
                self.max_keyframe_gap = max(self.max_keyframe_gap, pts - self.last_keyframe)
            self.last_keyframe = pts

    @property
    def span(self) -> float:
        return max(0.0, self.last_pts - self.first_pts) if self.first_pts is not None else 0.0

    def report(self) -> dict:
        return {
            "codec": self.codec, "packets": self.count, "missing_or_invalid_timestamps_or_size": self.missing,
            "corrupt_or_discard_packets": self.invalid,
            "nonincreasing_pts": self.nonincreasing_pts, "nonincreasing_dts": self.nonincreasing_dts,
            "max_pts_gap_s": round(self.max_pts_gap, 6), "max_dts_gap_s": round(self.max_dts_gap, 6),
            "first_pts_s": self.first_pts, "last_pts_s": self.last_pts,
            "packet_span_s": round(self.span, 6),
            "packets_per_second": round((self.count - 1) / self.span, 3) if self.span else None,
            "mean_payload_bps": round(self.bytes * 8 / self.span) if self.span else None,
            "first_packet_keyframe_flagged": self.first_keyframe,
            "max_keyframe_gap_s": round(self.max_keyframe_gap, 6),
        }


def parse_packet(line: str) -> dict:
    return dict(piece.split("=", 1) for piece in line.strip().split("|") if "=" in piece)


def qualify(tracks: dict[str, Track], minimum_seconds: float, video_gap: float, audio_gap: float,
            offset: float, decoded: bool, min_video_pps: float | None = None,
            min_audio_pps: float | None = None) -> list[str]:
    failures = []
    for kind, cap in (("video", video_gap), ("audio", audio_gap)):
        t = tracks[kind]
        if t.count < 2 or t.span < minimum_seconds:
            failures.append(f"{kind}: insufficient packet span")
        if t.missing or t.invalid or t.nonincreasing_pts or t.nonincreasing_dts:
            failures.append(f"{kind}: invalid, corrupt, missing or nonincreasing packet timing")
        if max(t.max_pts_gap, t.max_dts_gap) > cap:
            failures.append(f"{kind}: packet gap exceeds {cap:g}s")
    v, a = tracks["video"], tracks["audio"]
    for kind, track, floor in (("video", v, min_video_pps), ("audio", a, min_audio_pps)):
        if floor is not None and (not track.span or (track.count - 1) / track.span < floor):
            failures.append(f"{kind}: packet cadence below {floor:g}/s")
    if not v.first_keyframe:
        failures.append("video: first packet is not keyframe flagged")
    if v.first_pts is not None and a.first_pts is not None:
        if abs(v.first_pts - a.first_pts) > offset:
            failures.append("audio/video: initial timestamp offset exceeds limit")
        if abs(v.last_pts - a.last_pts) > offset:
            failures.append("audio/video: final timestamp offset exceeds limit")
    if not decoded:
        failures.append("full audio/video decode failed")
    return failures


def finite_positive(value: str) -> float:
    parsed = float(value)
    if not math.isfinite(parsed) or parsed <= 0:
        raise argparse.ArgumentTypeError("expected a finite positive number")
    return parsed


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("capture", type=Path, help="local capture, never a URL")
    p.add_argument("--minimum-seconds", type=finite_positive, required=True)
    p.add_argument("--width", type=int, default=1280)
    p.add_argument("--height", type=int, default=720)
    p.add_argument("--video-gap", type=finite_positive, default=.25)
    p.add_argument("--audio-gap", type=finite_positive, default=.10)
    p.add_argument("--av-offset", type=finite_positive, default=.25)
    p.add_argument("--min-video-pps", type=finite_positive)
    p.add_argument("--min-audio-pps", type=finite_positive)
    args = p.parse_args()
    path = args.capture.resolve(strict=True)
    if not path.is_file():
        p.error("expected a local regular capture file")
    source = str(path)
    probe = ["ffprobe", "-v", "error", "-protocol_whitelist", "file,pipe"]
    meta = subprocess.run(probe + ["-show_entries", "stream=index,codec_name,codec_type,width,height,sample_rate,channels",
                                    "-of", "json", source], capture_output=True, text=True)
    if meta.returncode or meta.stderr.strip():
        print(json.dumps({"pass": False, "failures": ["stream probe failed"]}))
        return 1
    streams = json.loads(meta.stdout)["streams"]
    if len(streams) != 2 or {s["codec_type"] for s in streams} != {"audio", "video"}:
        print(json.dumps({"pass": False, "failures": ["expected exactly one audio and one video stream"]}))
        return 1
    by_kind = {s["codec_type"]: s for s in streams}
    v, a = by_kind["video"], by_kind["audio"]
    if (v["codec_name"], v.get("width"), v.get("height")) != ("h264", args.width, args.height) or (
            a["codec_name"], a.get("sample_rate"), a.get("channels")) != ("aac", "48000", 2):
        print(json.dumps({"pass": False, "failures": ["codec, dimensions or audio layout do not match selected profile"]}))
        return 1
    tracks = {s["codec_type"]: Track(s["codec_name"]) for s in streams}
    ids = {str(s["index"]): s["codec_type"] for s in streams}
    with tempfile.TemporaryFile() as err:
        with subprocess.Popen(probe + ["-show_entries", "packet=stream_index,pts_time,dts_time,size,flags",
                                      "-of", "compact=p=0", source], stdout=subprocess.PIPE,
                              stderr=err, text=True) as child:
            for line in child.stdout:
                packet = parse_packet(line)
                kind = ids.get(packet.get("stream_index"))
                if kind is not None:
                    tracks[kind].add(packet)
            code = child.wait()
        err.seek(0)
        if code or err.read(1):
            print(json.dumps({"pass": False, "failures": ["packet probe failed"]}))
            return 1
    with tempfile.TemporaryFile() as err:
        decoded = subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-xerror",
                                  "-protocol_whitelist", "file,pipe", "-i", source,
                                  "-map", "0:v:0", "-map", "0:a:0", "-fps_mode", "passthrough",
                                  "-enc_time_base:v", "1:1000000", "-f", "null", "-"],
                                 stdout=subprocess.DEVNULL, stderr=err)
        err.seek(0)
        clean_decode = decoded.returncode == 0 and not err.read(1)
    failures = qualify(tracks, args.minimum_seconds, args.video_gap, args.audio_gap, args.av_offset, clean_decode, args.min_video_pps, args.min_audio_pps)
    result = {"pass": not failures, "failures": failures, "full_decode": clean_decode,
              "requested_profile": {"width": args.width, "height": args.height, "minimum_seconds": args.minimum_seconds,
                                    "video_gap_limit_s": args.video_gap, "audio_gap_limit_s": args.audio_gap,
                                    "av_timestamp_offset_limit_s": args.av_offset, "min_video_pps": args.min_video_pps,
                                    "min_audio_pps": args.min_audio_pps},
              "tracks": {kind: t.report() for kind, t in tracks.items()},
              "limitations": "Local encoded packet/decode qualification only; not acoustic sync, visible fidelity, viewer latency, or field reliability."}
    print(json.dumps(result, indent=2, allow_nan=False))
    return int(bool(failures))


if __name__ == "__main__":
    raise SystemExit(main())
