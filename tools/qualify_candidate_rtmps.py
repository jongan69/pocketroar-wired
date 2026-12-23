#!/usr/bin/env python3
"""CI-only real private RTMPS/FFmpeg receiver qualification of disposable candidate.
All host listeners bind 127.0.0.1; Android emulator uses host alias 10.0.2.2.
Creates disposable certificates and synthetic media only, no uploads.
"""
import argparse
import base64
import json
import pathlib
import select
import socket
import ssl
import subprocess
import tempfile
import threading
import time
import uuid

from verify_portable_test_reports import EXPECTED, verify_reports

RECEIVER_CASE = ("com.pocketroar.wired.RootEncoderPrivateRtmpsDeviceTest",
                 "privateTrustedTlsMediaAndCertificateRejection")
DEVICES = {"wiredApi34", "wiredApi36"}
ROOT = pathlib.Path(__file__).resolve().parents[1]


def openssl(*args, cwd):
    subprocess.run(["openssl", *args], cwd=cwd, check=True,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def certificates(folder):
    openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
            "-subj", "/CN=Wired ephemeral private QA CA", "-keyout", "ca.key",
            "-out", "ca.pem", "-addext", "basicConstraints=critical,CA:TRUE",
            "-addext", "keyUsage=critical,keyCertSign,cRLSign", cwd=folder)
    openssl("x509", "-in", "ca.pem", "-outform", "DER", "-out", "ca.der", cwd=folder)
    for i, (name, alt) in enumerate((("valid", "IP:10.0.2.2"), ("wrong", "DNS:wrong.invalid")), 2):
        openssl("req", "-new", "-newkey", "rsa:2048", "-nodes",
                "-subj", "/CN=Wired ephemeral private QA leaf",
                "-keyout", f"{name}.key", "-out", f"{name}.csr", cwd=folder)
        (folder / f"{name}.ext").write_text(
            f"basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\nsubjectAltName={alt}\n")
        openssl("x509", "-req", "-in", f"{name}.csr", "-CA", "ca.pem", "-CAkey", "ca.key",
                "-set_serial", str(i), "-days", "1", "-extfile", f"{name}.ext",
                "-out", f"{name}.pem", cwd=folder)


def listen():
    stream = socket.socket(socket.AF_INET,socket.SOCK_STREAM)
    stream.bind(("127.0.0.1",0))
    stream.listen(1)
    stream.settimeout(480)
    return stream


def context(folder,name):
    result=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    result.minimum_version=ssl.TLSVersion.TLSv1_2
    result.load_cert_chain(folder/f"{name}.pem",folder/f"{name}.key")
    return result


def negative(listener, tls_context, receipt):
    try:
        sock,_=listener.accept()
        sock.settimeout(12)
        with sock:
            try:
                with tls_context.wrap_socket(sock,server_side=True) as _:
                    receipt["result"]="unexpected-tls-accept"
            except ssl.SSLError:
                receipt["result"]="tls-rejected-before-application-data"
    except (OSError, TimeoutError):
        receipt["result"]="transport-or-timeout-not-qualified"


def relay(listener,tls_context,port,receipt):
    try:
        sock,_=listener.accept()
        sock.settimeout(15)
        with sock, tls_context.wrap_socket(sock,server_side=True) as client:
            receipt["tls_version"]=client.version()
            with socket.create_connection(("127.0.0.1",port),timeout=10) as backend:
                backend.settimeout(10)
                end=time.monotonic()+120
                receipt["bytes_to_receiver"]=0
                receipt["bytes_from_receiver"]=0
                while time.monotonic()<end:
                    if client.pending():
                        ready=[client]
                    else:
                        ready,_,_=select.select([client,backend],[],[],.25)
                    for side in ready:
                        payload=side.recv(65536)
                        if not payload:
                            receipt["result"]="closed"
                            return
                        if side is client:
                            backend.sendall(payload)
                            receipt["bytes_to_receiver"]+=len(payload)
                        else:
                            client.sendall(payload)
                            receipt["bytes_from_receiver"]+=len(payload)
                receipt["result"]="timeout-not-qualified"
    except (OSError, SSLProblem):
        receipt["result"]="relay-failed"


# ssl.SSLError is an OSError, keep the exception list explicit.
SSLProblem=ssl.SSLError


def run(app,device):
    app=app.resolve()
    if device not in DEVICES or (app/".git").exists() or app==ROOT or ROOT in app.parents:
        raise ValueError("Run only against a disposable CI app copy")
    with tempfile.TemporaryDirectory(prefix="wired-private-rtmps-") as tmp:
        folder=pathlib.Path(tmp)
        certificates(folder)
        key="wired-fixture-"+uuid.uuid4().hex
        metadata="wired-fixture-"+uuid.uuid4().hex
        backend_listener=listen()
        backend_port=backend_listener.getsockname()[1]
        backend_listener.close()
        valid,wrong,untrusted=listen(),listen(),listen()
        receipts=[{}, {}, {}]
        threads=[
            threading.Thread(target=relay,args=(valid,context(folder,"valid"),backend_port,receipts[0]),daemon=True),
            threading.Thread(target=negative,args=(wrong,context(folder,"wrong"),receipts[1]),daemon=True),
            threading.Thread(target=negative,args=(untrusted,context(folder,"valid"),receipts[2]),daemon=True),
        ]
        output=folder/"private-capture.flv"
        ffmpeg_log=folder/"receiver.log"
        with ffmpeg_log.open("wb") as log:
            receiver=subprocess.Popen(["ffmpeg","-nostdin","-hide_banner","-loglevel","warning",
                "-listen","1","-timeout","480","-i",f"rtmp://127.0.0.1:{backend_port}/live/{key}",
                "-map","0:v:0","-map","0:a:0","-c","copy","-f","flv",str(output)],
                stdout=subprocess.DEVNULL,stderr=log)
            try:
                for t in threads:t.start()
                time.sleep(.3)
                if receiver.poll() is not None:
                    raise RuntimeError("Private FFmpeg receiver failed to start (raw logs withheld)")
                ca=base64.b64encode((folder/"ca.der").read_bytes()).decode("ascii")
                classes=",".join(sorted({c for c,_ in EXPECTED}|{RECEIVER_CASE[0]}))
                args={"class":classes,
                      "wired_tls_fixture_key":key,"wired_tls_fixture_metadata":metadata,"wired_tls_fixture_ca":ca,
                      "wired_tls_valid_port":str(valid.getsockname()[1]),
                      "wired_tls_wrong_port":str(wrong.getsockname()[1]),
                      "wired_tls_untrusted_port":str(untrusted.getsockname()[1])}
                command=["./gradlew","--no-daemon",f":app:{device}DebugAndroidTest",
                    "-Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader_indirect",
                    "-PwiredDebugMode=true","-PwiredLabServer=rtmp://127.0.0.1:19355/live","-PwiredLabKey=wired-test"]
                command.extend(f"-Pandroid.testInstrumentationRunnerArguments.{k}={v}" for k,v in args.items())
                subprocess.run(command,cwd=app,check=True,timeout=900)
                count=verify_reports(app/f"app/build/outputs/androidTest-results/managedDevice/debug/{device}",
                                     expected=EXPECTED|{RECEIVER_CASE})
                print(f"PASS: {count} exact candidate instrumentation cases on {device}")
                for t in threads:t.join(15)
                if any(t.is_alive() for t in threads):
                    raise RuntimeError("TLS fixture did not finish")
                print(json.dumps({"private_tls_receipts":receipts,"device":device},sort_keys=True))
                if any(r.get("result")!="tls-rejected-before-application-data" for r in receipts[1:]):
                    raise RuntimeError("Wrong-host or untrusted TLS did not independently reject")
                good=receipts[0]
                if (good.get("result")!="closed" or good.get("tls_version") not in ("TLSv1.2","TLSv1.3")
                    or good.get("bytes_to_receiver",0)<10000 or good.get("bytes_from_receiver",0)<100):
                    raise RuntimeError("Did not observe complete successful TLS relay traffic")
                try:receiver.wait(timeout=15)
                except subprocess.TimeoutExpired:raise RuntimeError("Private FFmpeg receiver did not close")
                if not output.is_file() or output.stat().st_size<10000:
                    raise RuntimeError("Missing private media capture")
                subprocess.run(["python3",str(ROOT/"tools/qualify_receiver.py"),str(output),
                    "--minimum-seconds","5","--min-video-pps","20","--min-audio-pps","38",
                    "--video-gap",".5","--audio-gap",".15","--av-offset",".5"],check=True)
            finally:
                for listener in (valid,wrong,untrusted):listener.close()
                if receiver.poll() is None:
                    receiver.terminate()
                    try:receiver.wait(timeout=5)
                    except subprocess.TimeoutExpired:receiver.kill();receiver.wait(timeout=5)


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--app",type=pathlib.Path,required=True)
    parser.add_argument("--device",choices=sorted(DEVICES),required=True)
    a=parser.parse_args()
    run(a.app,a.device)
