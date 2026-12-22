#!/usr/bin/env python3
"""Summarize an explicitly supplied private benchmark; no media upload or provider access."""
import argparse
import json
import statistics
import subprocess
from pathlib import Path


def sender_summary(text: str) -> dict:
    rows=[]
    for line in text.splitlines():
        if 'LAB_ABR,' not in line:
            continue
        row=[int(x) for x in line.split('LAB_ABR,',1)[1].strip().split(',')]
        if len(row)!=7 or min(row)<0:
            raise ValueError('Invalid LAB_ABR row; expected seven nonnegative integers')
        if rows and row[0]<=rows[-1][0]:
            raise ValueError('Elapsed timestamps reset or duplicate; use one session per file')
        rows.append(row)
    if not rows:
        raise ValueError('No sender metrics found')
    first,last=rows[0],rows[-1]
    return {'samples':len(rows),'elapsed_ms':last[0],'min_video_target_bps':min(r[1] for r in rows),
            'peak_queue_bytes':max(r[2] for r in rows),'end_queue_bytes':last[2],
            'video_packets_sent':last[3],'video_packets_dropped':last[4],'audio_packets_dropped':last[5],
            'min_requested_fps':min(r[6] for r in rows),'end_requested_fps':last[6],
            'zero_queue_samples':sum(r[2]==0 for r in rows)}


def packet_summary(data: dict) -> dict:
    streams={}
    for stream in data.get('streams',[]):
        streams[stream['index']]={'codec_type':stream.get('codec_type'),'codec_name':stream.get('codec_name'),'pts':[],'dts':[]}
    for packet in data.get('packets',[]):
        stream=streams.get(packet['stream_index'])
        if stream is None: continue
        for field in ('pts','dts'):
            value=packet.get(field+'_time')
            if value is not None and value!='N/A': stream[field].append(float(value))
    out=[]
    for index,stream in streams.items():
        summary={'stream_index':index,'codec_type':stream['codec_type'],'codec_name':stream['codec_name']}
        for field in ('pts','dts'):
            values=stream[field]; gaps=[b-a for a,b in zip(values,values[1:])]
            summary[field+'_count']=len(values)
            summary[field+'_nonincreasing']=sum(g<=0 for g in gaps)
            summary[field+'_max_gap_s']=round(max(gaps),6) if gaps else None
            summary[field+'_median_gap_s']=round(statistics.median(gaps),6) if gaps else None
        out.append(summary)
    return {'streams':out}


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('metrics',type=Path);parser.add_argument('capture',type=Path)
    args=parser.parse_args()
    probe=subprocess.run(['ffprobe','-v','error','-show_entries','stream=index,codec_type,codec_name:packet=stream_index,pts_time,dts_time','-of','json',str(args.capture.resolve())],capture_output=True,text=True,check=True)
    if probe.stderr.strip(): raise SystemExit('Capture probe emitted errors; do not interpret it as clean.')
    result={'sender':sender_summary(args.metrics.read_text()),'receiver':packet_summary(json.loads(probe.stdout))}
    print(json.dumps(result,indent=2))

if __name__=='__main__': main()
