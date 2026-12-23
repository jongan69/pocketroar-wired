#!/usr/bin/env bash
# Reproducibly prepare a Java-only, opt-in candidate without modifying the
# original AAR, the Sony SDK repository, or the user's existing app.
set -euo pipefail
repo=$(cd "$(dirname "$0")/../.." && pwd)
: "${ANDROID_HOME:?Set ANDROID_HOME with Android SDK 34 and build-tools 34}"
: "${JAVA_HOME:?Set JAVA_HOME to JDK 17}"
output="${1:?Pass a new output AAR file outside the source checkout}"
work=$(mktemp -d "${TMPDIR:-/tmp}/wired-direct-source.XXXXXX")
git -C "$work" init -q
git -C "$work" remote add origin https://github.com/jongan69/expo-sony-camera.git
git -C "$work" fetch --depth 1 --filter=blob:none origin b789e93cb6cbcd4a0e5528e82da58c964de567a1
git -C "$work" sparse-checkout init --cone
git -C "$work" sparse-checkout set third_party/UVCAndroid
git -C "$work" checkout --detach FETCH_HEAD
test "$(git -C "$work" rev-parse HEAD)" = b789e93cb6cbcd4a0e5528e82da58c964de567a1
git -C "$work" -c core.whitespace=cr-at-eol apply --check "$repo/native/uvc-perf/direct-surface.patch"
git -C "$work" -c core.whitespace=cr-at-eol apply "$repo/native/uvc-perf/direct-surface.patch"
src="$work/third_party/UVCAndroid"
(cd "$src" && ./gradlew --no-daemon :libuvccamera:compileReleaseJavaWithJavac)
classes="$src/libuvccamera/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes"
python3 "$repo/native/uvc-perf/repack-direct-aar.py" "$repo/app/libs/UVCAndroid-sony-bulk-patched.aar" "$classes" "$output"
echo "Corresponding patched source: $work"
