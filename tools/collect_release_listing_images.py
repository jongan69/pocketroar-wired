#!/usr/bin/env python3
"""Bounded CI-only output collector for actual release-view renders and branding.
No system screenshot, no real credentials, no device or public network.
"""
import argparse
import pathlib
import socket
import struct
import subprocess
import threading
import uuid

DIMENSIONS={
 "wired-listing-01-studio.png":{(1920,1080),(1080,1920)},
 "wired-listing-02-destination.png":{(1920,1080),(1080,1920)},
 "wired-listing-03-quality.png":{(1920,1080),(1080,1920)},
 "wired-listing-04-device-check.png":{(1920,1080),(1080,1920)},
 "wired-app-icon.png":{(512,512)},
 "wired-feature-graphic.jpg":{(1024,500)},
}
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAX_IMAGE=8*1024*1024


def read_exact(conn,n):
    data=bytearray()
    while len(data)<n:
        chunk=conn.recv(min(n-len(data),65536))
        if not chunk:raise ValueError("Truncated image transfer")
        data.extend(chunk)
    return bytes(data)


def field(conn):
    size=struct.unpack(">H",read_exact(conn,2))[0]
    if not 1<=size<=128:raise ValueError("Invalid fixture field length")
    return read_exact(conn,size).decode("ascii")


def dimensions(name,data):
    if name.endswith(".png"):
        if data[:8]!=b"\x89PNG\r\n\x1a\n" or data[12:16]!=b"IHDR" or data[-8:-4]!=b"IEND":
            raise ValueError("Invalid PNG")
        # Google Play screenshots are 24-bit RGB (no alpha); the square
        # launcher icon is intentionally allowed its 32-bit RGBA channel.
        expected_mode=6 if name=="wired-app-icon.png" else 2
        if data[24]!=8 or data[25]!=expected_mode:
            raise ValueError(f"Wrong Play PNG pixel format: {name}")
        return struct.unpack(">II",data[16:24])
    if data[:2]!=b"\xff\xd8" or data[-2:]!=b"\xff\xd9":raise ValueError("Invalid JPEG")
    p=2
    while p+4<len(data):
        if data[p]!=0xff:raise ValueError("JPEG marker missing")
        while data[p]==0xff:p+=1
        marker=data[p];p+=1
        if marker==0xda:break
        n=struct.unpack_from(">H",data,p)[0]
        if n<2 or p+n>len(data):raise ValueError("Invalid JPEG segment")
        if marker in (0xc0,0xc1,0xc2):
            h,w=struct.unpack_from(">HH",data,p+3)
            return w,h
        p+=n
    raise ValueError("Missing JPEG frame dimensions")


def collect(listener,nonce,out,receipt):
    try:
        seen=set()
        while seen!=set(DIMENSIONS):
            conn,_=listener.accept()
            with conn:
                conn.settimeout(10)
                if field(conn)!=nonce:raise ValueError("Wrong disposable collector nonce")
                name=field(conn)
                if name not in DIMENSIONS or name in seen:raise ValueError("Unexpected/duplicate image")
                size=struct.unpack(">I",read_exact(conn,4))[0]
                if not 1000<size<MAX_IMAGE:raise ValueError("Unbounded or empty image")
                data=read_exact(conn,size)
                wh=dimensions(name,data)
                if wh not in DIMENSIONS[name]:raise ValueError(f"Wrong native dimensions: {name}: {wh}")
                if name.startswith("wired-listing-") and size<20000:
                    raise ValueError("Unexpectedly empty release view")
                (out/name).write_bytes(data)
                seen.add(name)
                print(f"{name}: {wh[0]}x{wh[1]}, {size} bytes",flush=True)
                conn.sendall(b"\x01")
        receipt["passed"]=True
    except Exception as exc:
        receipt["error"]=str(exc)


def run(app,out):
    app=app.resolve();out=out.resolve()
    if app==ROOT or ROOT in app.parents or (app/".git").exists():
        raise ValueError("Only disposable release test copy supported")
    if out.exists():raise ValueError("Output folder must be new")
    out.mkdir(parents=True)
    nonce="wired-listing-"+uuid.uuid4().hex
    receipt={}
    with socket.socket(socket.AF_INET,socket.SOCK_STREAM) as listener:
        listener.bind(("127.0.0.1",0));listener.listen(1);listener.settimeout(480)
        thread=threading.Thread(target=collect,args=(listener,nonce,out,receipt),daemon=True)
        thread.start()
        subprocess.run(["./gradlew","--no-daemon",":app:wiredApi36ReleaseAndroidTest",
            "-Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader_indirect",
            "-Pandroid.testInstrumentationRunnerArguments.class=com.pocketroar.wired.ReleaseListingImagesDeviceTest",
            f"-Pandroid.testInstrumentationRunnerArguments.wired_listing_nonce={nonce}",
            f"-Pandroid.testInstrumentationRunnerArguments.wired_listing_output_port={listener.getsockname()[1]}"],
            cwd=app,check=True,timeout=900)
        thread.join(10)
        if thread.is_alive() or not receipt.get("passed"):
            raise RuntimeError("Listing image collection failed: "+receipt.get("error","incomplete output"))
    if {f.name for f in out.iterdir()}!=set(DIMENSIONS):
        raise RuntimeError("Incomplete/extra listing image output")
    print("PASS: four actual neutral release UI views, one actual launcher icon, one distinct branded feature graphic")


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--app",type=pathlib.Path,required=True)
    p.add_argument("--out",type=pathlib.Path,required=True)
    a=p.parse_args()
    run(a.app,a.out)
