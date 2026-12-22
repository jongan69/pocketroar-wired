#!/usr/bin/env bash
# Execute on one explicitly selected, authorized ARM64 Android test device.
# No camera, microphone, account, stream, or root access.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${ANDROID_HOME:?Set ANDROID_HOME to an installed Android SDK}"
: "${ANDROID_SERIAL:?Set ANDROID_SERIAL to the intended test device from adb devices}"
NDK="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/26.1.10909125}"
ADB="$ANDROID_HOME/platform-tools/adb"
CLANG=$(find "$NDK/toolchains/llvm/prebuilt" -name aarch64-linux-android26-clang++ -print -quit)
test -x "$CLANG" || { echo 'Install NDK 26.1.10909125'; exit 1; }
work=$(mktemp -d "${TMPDIR:-/tmp}/wired-perf.XXXXXX")
mkdir -p "$work/fixtures" "$work/lib"
sha256() { shasum -a 256 "$1" | cut -d ' ' -f 1; }
aar=app/libs/UVCAndroid-sony-bulk-patched.aar
test "$(sha256 "$aar")" = 4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9
ref=b789e93cb6cbcd4a0e5528e82da58c964de567a1
header="https://raw.githubusercontent.com/jongan69/expo-sony-camera/$ref/third_party/UVCAndroid/libuvccamera/src/main/jni/libjpeg-turbo/turbojpeg.h"
curl --proto '=https' -fsSL "$header" -o "$work/turbojpeg.h"
test "$(sha256 "$work/turbojpeg.h")" = b5889eb2c396f85bdd07af494fbc3623d9316b4bd4d852d20b50ba20fac94281
unzip -p "$aar" jni/arm64-v8a/libjpeg-turbo212.so > "$work/lib/libjpeg-turbo212.so"
"$CLANG" -std=c++17 -O3 -static-libstdc++ -I"$work" native/uvc-perf/decoder_bench.cpp -L"$work/lib" -ljpeg-turbo212 -o "$work/decoder-bench"
for size in 720 1080; do
  if [[ "$size" = 720 ]]; then dims=1280x720; else dims=1920x1080; fi
  ffmpeg -hide_banner -loglevel error -f lavfi -i "testsrc2=s=$dims:r=30" -frames:v 4 -q:v 2 -threads 1 "$work/fixtures/$size-%02d.jpg"
done
test "$("$ADB" shell getprop ro.product.cpu.abilist | tr -d '\r' | cut -d ',' -f 1)" = arm64-v8a
device_dir=$("$ADB" shell mktemp -d /data/local/tmp/wired-perf.XXXXXX | tr -d '\r')
[[ "$device_dir" =~ ^/data/local/tmp/wired-perf\.[A-Za-z0-9]+$ ]]
"$ADB" push "$work/decoder-bench" "$work/lib/libjpeg-turbo212.so" "$work/fixtures/" "$device_dir/"
"$ADB" shell "chmod 700 '$device_dir/decoder-bench'; cd '$device_dir' && LD_LIBRARY_PATH='$device_dir' ./decoder-bench fixtures/720-*.jpg && LD_LIBRARY_PATH='$device_dir' ./decoder-bench fixtures/1080-*.jpg"
echo "Temporary synthetic benchmark files: $work and $device_dir"
