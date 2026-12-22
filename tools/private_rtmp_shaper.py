#!/usr/bin/env python3
"""Deterministic one-client TCP RTMP test relay; forwards to loopback only.

No credentials, public network, capture, or OS traffic shaping. The uplink is
paced in userspace, and its small socket receive buffer applies backpressure.
The fixture is synthetic; TCP buffering means it is not a cellular emulator.
"""
import argparse
import ipaddress
import socket
import threading
import time


def parse_phase(value):
    try:
        duration,rate=map(int,value.split(':'))
        if not 1<=duration<=300 or not 0<=rate<=100_000: raise ValueError()
        return duration,rate
    except ValueError:
        raise argparse.ArgumentTypeError('phase must be seconds:kbps; zero rate is a stall')


def phase_at(elapsed, phases, fallback):
    for index,(duration,rate) in enumerate(phases):
        if elapsed<duration: return index,rate
        elapsed-=duration
    return len(phases),fallback


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--bind', required=True, help='RFC1918 or loopback IPv4 address')
    parser.add_argument('--port', type=int, default=19360)
    parser.add_argument('--receiver-port', type=int, default=19361)
    parser.add_argument('--stable-seconds', type=int, default=12)
    parser.add_argument('--limited-seconds', type=int, default=32)
    parser.add_argument('--fast-kbps', type=int, default=8000)
    parser.add_argument('--slow-kbps', type=int, default=1300)
    parser.add_argument('--phase',type=parse_phase,action='append',help='Repeat bounded seconds:kbps phases; 0 stalls uplink')
    parser.add_argument('--disconnect-after',type=int,default=0,help='Close single private connection after N seconds')
    args = parser.parse_args()
    phases=args.phase or [(args.stable_seconds,args.fast_kbps),(args.limited_seconds,args.slow_kbps)]
    if sum(d for d,_ in phases)>300 or not 0<=args.disconnect_after<=300: parser.error('Keep schedule and disconnect bounded to 300s')
    addr = ipaddress.IPv4Address(args.bind)
    permitted = any(addr in ipaddress.IPv4Network(n) for n in ('10.0.0.0/8','172.16.0.0/12','192.168.0.0/16','127.0.0.0/8'))
    if not permitted or min(args.fast_kbps,args.slow_kbps,args.stable_seconds,args.limited_seconds) <= 0:
        parser.error('Use a private lab address and positive durations/rates')
    with socket.socket() as listener:
        listener.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1)
        listener.setsockopt(socket.SOL_SOCKET,socket.SO_RCVBUF,16384)
        listener.bind((args.bind,args.port)); listener.listen(1); listener.settimeout(60)
        print('relay ready',flush=True)
        client,_ = listener.accept()
        with client, socket.create_connection(('127.0.0.1',args.receiver_port),timeout=10) as receiver:
            client.settimeout(1); receiver.settimeout(None)
            client.setsockopt(socket.SOL_SOCKET,socket.SO_RCVBUF,16384)
            start = time.monotonic()
            def downlink():
                try:
                    while data := receiver.recv(16384): client.sendall(data)
                except OSError: pass
                finally:
                    try: client.shutdown(socket.SHUT_WR)
                    except OSError: pass
            reverse=threading.Thread(target=downlink,daemon=True); reverse.start()
            last_phase=None; total=0; next_send=start
            try:
                while True:
                    now=time.monotonic(); elapsed=now-start
                    if args.disconnect_after and elapsed>=args.disconnect_after:
                        print(f'{elapsed:.3f},intentional_disconnect',flush=True); break
                    phase,kbps=phase_at(elapsed,phases,args.fast_kbps)
                    if phase!=last_phase:
                        print(f'{elapsed:.3f},phase={phase},kbps={kbps},bytes_forwarded={total}',flush=True); last_phase=phase
                    if kbps==0:
                        time.sleep(.02)
                        continue
                    try: data=client.recv(8192)
                    except socket.timeout: continue
                    if not data: break
                    rate=kbps*1000/8
                    next_send=max(next_send,now)+len(data)/rate
                    time.sleep(max(0,next_send-time.monotonic()))
                    receiver.sendall(data); total+=len(data)
            except OSError as error: print(f'relay stop: {type(error).__name__}',flush=True)
            finally:
                try: receiver.shutdown(socket.SHUT_WR)
                except OSError: pass
                reverse.join(timeout=2)
                print(f'finished,bytes_forwarded={total}',flush=True)

if __name__ == '__main__':
    main()
