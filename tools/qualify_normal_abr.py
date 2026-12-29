#!/usr/bin/env python3
"""Offline qualification of real sender telemetry and local relay phase logs.
No provider traffic, credentials, network shaping or device access here.
"""
import re

PREFIX = "INSTRUMENTATION_STATUS: normal_abr_metric=NORMAL_ABR,"
CEILING, FLOOR, AUDIO = 3_500_000, 800_000, 128_000
SAMPLES = 110
# Sender and host clocks are relative to app launch and relay connection, so
# only broad phase agreement is checked. Policy step sizes and freshness are exact.
PHASES = (18, 32, 75)
RATES = (8000, 2400, 8000)


def qualify_normal(raw, relay_log):
    failures = []
    rows = []
    for line in raw.splitlines():
        if not line.startswith(PREFIX):
            continue
        try:
            row = tuple(int(x) for x in line[len(PREFIX):].split(","))
            if len(row) != 11:
                raise ValueError()
            rows.append(row)
        except ValueError:
            failures.append("malformed real sender sample")
    report = {"samples": len(rows), "failures": failures}
    if len(rows) != SAMPLES:
        failures.append("expected exact sender sample count")
    phases = [(float(t), int(p), int(r), int(b)) for t,p,r,b in re.findall(
        r"(?m)^([0-9.]+),phase=(\d+),kbps=(\d+),bytes_forwarded=(\d+)$", relay_log)]
    report["relay_phases"] = [list(x[:3]) for x in phases]
    if len(phases) != 3 or tuple(x[1] for x in phases)!=(0,1,2) or tuple(x[2] for x in phases)!=RATES:
        failures.append("did not observe exact stable/throttled/recovered private connection phases")
    elif not (phases[0][0] < 1 and abs(phases[1][0]-18)<2 and abs(phases[2][0]-50)<2
              and phases[0][3]<phases[1][3]<phases[2][3]):
        failures.append("actual relay phase timing or byte progression invalid")
    if "finished,bytes_forwarded=" not in relay_log:
        failures.append("single private relay did not finish")
    if not rows:
        report["pass"]=False
        return report

    # Sample tuple: launch elapsed, real callback sampleAt relative launch,
    # requested video, actual queue bytes, actual wire bitrate, sent video,
    # sent audio, dropped video, dropped audio, requested fps, audio bitrate.
    downs, ups = [], []
    last_change=None
    for i,r in enumerate(rows):
        t,stamp,target,queue,wire,sv,sa,dv,da,fps,audio=r
        if t<0 or not FLOOR<=target<=CEILING or min(queue,wire,sv,sa,dv,da)<0 or fps!=30 or audio!=AUDIO:
            failures.append("invalid telemetry, target, audio bitrate or frame cadence")
            break
        if i==0:
            if target!=CEILING or sv<=0 or sa<=0:
                failures.append("initial live source missing or preset differs")
            continue
        old=rows[i-1]
        if not (0<t-old[0]<=3000 and sv>=old[5] and sa>=old[6]
                and dv>=old[7] and da>=old[8] and stamp>=old[1]):
            failures.append("reset, nonmonotonic counters, or missing sender cadence")
            break
        if target==old[2]:
            continue
        # Every requested change must be connected to some actual recent fresh
        # provider callback; never prove a change with stale synthetic statistics.
        fresh=[v for v in rows[max(i-4,0):i+1] if 0<=v[0]-v[1]<=3000]
        if not fresh:
            failures.append("target changed without recent fresh RootEncoder telemetry")
        if target<old[2]:
            expected=max(FLOOR,(old[2]*3//4//100_000)*100_000)
            if target!=expected:
                failures.append("downshift not exact conservative bounded step")
            if last_change is not None and t-last_change<4000:
                failures.append("downshift cooldown shorter than observed 5s minus sample tolerance")
            high=max(48_000,(old[2]+AUDIO)//32)
            pressure=any(v[3]>=high for v in fresh) or dv>rows[max(i-4,0)][7] or da>rows[max(i-4,0)][8]
            if not pressure:
                failures.append("downshift lacks actual queue/loss evidence")
            downs.append((t,target))
        else:
            expected=min(CEILING,old[2]+min(300_000,max(100_000,old[2]//10)))
            if target!=expected:
                failures.append("recovery not exact conservative bounded step")
            if last_change is None or t-last_change<14_000:
                failures.append("recovery shorter than observed 15s minus sampling tolerance")
            # Policy itself requires 15s clean; telemetry confirms fresh progress
            # and near-budget wire throughput appeared in each recovery interval.
            high=max(48_000,(old[2]+AUDIO)//32)
            clean=any(v[3]<high//4 and v[4]>=(old[2]+AUDIO)*8//10 for v in fresh)
            if not clean:
                failures.append("recovery lacked actual low queue / near-budget sent throughput")
            ups.append((t,target))
        last_change=t
    report["downshifts"],report["recovery_steps"]=downs,ups
    report["min_requested_video_bps"]=min(r[2] for r in rows)
    report["final_requested_video_bps"]=rows[-1][2]
    report["final_sent_video_packets"]=rows[-1][5]
    report["final_sent_audio_packets"]=rows[-1][6]
    report["final_dropped_video_packets"]=rows[-1][7]
    report["final_dropped_audio_packets"]=rows[-1][8]
    if not downs or not any(12_000<=t<=56_000 for t,_ in downs):
        failures.append("no actual downshift during shaped pressure")
    if not ups or not any(t>=58_000 for t,_ in ups):
        failures.append("no actual gradual recovery after the relay stabilizes")
    if rows[-1][7]!=0 or rows[-1][8]!=0:
        failures.append("real encoded video or audio packet dropped")
    # Video and audio counters must keep progressing through the entire
    # run; final receiver decode separately checks packet timebase and gaps.
    for i in range(5,len(rows)):
        if rows[i][5]<=rows[i-5][5] or rows[i][6]<=rows[i-5][6]:
            failures.append("sender video/audio stopped advancing for five samples")
            break
    report["pass"]=not failures
    return report
