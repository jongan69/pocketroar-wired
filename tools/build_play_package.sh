#!/usr/bin/env bash
# Pinned, unsigned, no artifact download/publish and no signing credentials.
set -euo pipefail
: "${ANDROID_HOME:?Android SDK required}"
: "${RUNNER_TEMP:?Private ephemeral runner temp required}"
sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
zipalign="$ANDROID_HOME/build-tools/36.0.0/zipalign"
if [[ ! -f "$ANDROID_HOME/platforms/android-36/android.jar" || ! -x "$zipalign" ]]; then
  "$sdkmanager" "platforms;android-36" "build-tools;36.0.0"
fi
bundletool="$RUNNER_TEMP/pocketroar-bundletool-1.18.3.jar"
curl --fail --silent --show-error --location --retry 2 \
  https://github.com/google/bundletool/releases/download/1.18.3/bundletool-all-1.18.3.jar -o "$bundletool"
printf '%s  %s\n' a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29 "$bundletool" | sha256sum --check
# Deliberately try to inject debug-only fixtures; artifact verification must
# prove they do not leak into release BuildConfig or compiled DEX.
WIRED_DEBUG_MODE=true WIRED_LAB_SERVER=rtmp://127.0.0.1:19355/play-ci-sentinel WIRED_LAB_KEY=play-ci-lab-sentinel \
 ./gradlew --no-daemon --dependency-verification strict :app:testReleaseUnitTest :app:lintRelease :app:bundleRelease :app:assembleRelease
extra=()
if [[ "${1:-}" == "--require-store-ready" ]]; then
  extra=(--require-store-ready --expected-version-code "${PLAY_VERSION_CODE:?Approved version required}")
elif [[ $# != 0 ]]; then
  exit 2
fi
python3 tools/verify_play_package.py \
 --aab app/build/outputs/bundle/release/app-release.aab \
 --apk app/build/outputs/apk/release/app-release-unsigned.apk \
 --buildconfig app/build/generated/source/buildConfig/release/com/pocketroar/wired/BuildConfig.java \
 --runtime-notices app/build/generated/pocketroarRuntimeNotices \
 --bundletool "$bundletool" --zipalign "$zipalign" "${extra[@]}" | tee "$RUNNER_TEMP/pocketroar-unsigned-package-receipt.json"
