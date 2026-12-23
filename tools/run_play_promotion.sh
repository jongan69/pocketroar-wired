#!/usr/bin/env bash
set -euo pipefail
: "${PLAY_OPERATION:?}" "${PLAY_MODE:?}" "${PLAY_TAG:?}" "${PLAY_SOURCE_COMMIT:?}" "${PLAY_VERSION_CODE:?}" "${PLAY_CONFIRMATION:?}"
[[ "$PLAY_CONSOLE_EXCLUSIVE_CONFIRMED" == true ]]
[[ "$PLAY_VERSION_CODE" =~ ^[0-9]+$ && "$PLAY_PREVIOUS_VERSION" =~ ^[0-9]+$ && "$PLAY_EXPECTED_BPS" =~ ^[0-9]+$ && "$PLAY_NEXT_BPS" =~ ^[0-9]+$ ]]
case "$PLAY_MODE" in
  observe) prefix=OBSERVE;;
  apply) prefix=AUTHORIZE
    [[ "$PLAY_OPERATION" != internal-draft && "$PLAY_SIGNED_SHA" =~ ^[0-9a-f]{64}$ && "$PLAY_TARGET_DIGEST" =~ ^[0-9a-f]{64}$ ]];;
  *) exit 2;;
esac
op=${PLAY_OPERATION//-/_}
[[ "$PLAY_CONFIRMATION" == "${prefix}_${op^^}_$PLAY_VERSION_CODE" ]]
python3 tools/play_release_identity.py --operation "$PLAY_OPERATION" --tag "$PLAY_TAG" --commit "$PLAY_SOURCE_COMMIT" --version-code "$PLAY_VERSION_CODE"
if [[ "${1:-}" == preflight ]]; then
  python3 tools/verify_release_tag_ci.py --tag "$PLAY_TAG" --commit "$PLAY_SOURCE_COMMIT"
  exit 0
fi
[[ $# == 0 && "$PLAY_PROMOTION_ENABLED" == true && "$GITHUB_REF" == refs/heads/main ]]
args=()
if [[ "$PLAY_MODE" == observe ]]; then args=(--observe-only); fi
python3 tools/play_promotion.py --operation "$PLAY_OPERATION" --tag "$PLAY_TAG" --commit "$PLAY_SOURCE_COMMIT" \
 --version-code "$PLAY_VERSION_CODE" --signed-bundle-sha256 "$PLAY_SIGNED_SHA" --previous-version-code "$PLAY_PREVIOUS_VERSION" \
 --expected-bps "$PLAY_EXPECTED_BPS" --next-bps "$PLAY_NEXT_BPS" --expected-target-digest "$PLAY_TARGET_DIGEST" \
 --confirmation "$PLAY_CONFIRMATION" "${args[@]}"
