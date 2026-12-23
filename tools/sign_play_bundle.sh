#!/usr/bin/env bash
# Never run unless the protected owner-approved draft job passed the unsigned
# package gate. No key generation. Only owner-provided upload key, not app key.
set -euo pipefail
set +x
[[ "${GITHUB_REF:-}" == refs/heads/main && "${PLAY_DRAFT_UPLOAD_ENABLED:-}" == true ]]
: "${RUNNER_TEMP:?}" "${PLAY_UPLOAD_KEYSTORE_B64:?}" "${PLAY_UPLOAD_STORE_PASSWORD:?}" "${PLAY_UPLOAD_KEY_PASSWORD:?}" "${PLAY_UPLOAD_KEY_ALIAS:?}" "${PLAY_UPLOAD_CERT_SHA256:?}"
[[ "$PLAY_UPLOAD_KEY_ALIAS" =~ ^[a-zA-Z0-9._-]+$ ]]
[[ "$PLAY_UPLOAD_CERT_SHA256" =~ ^[a-fA-F0-9]{64}$ ]]
keydir=$(mktemp -d "$RUNNER_TEMP/pocketroar-upload-key.XXXXXX")
trap 'rm -f "$keydir/upload.keystore"; rmdir "$keydir"' EXIT
umask 077
printf '%s' "$PLAY_UPLOAD_KEYSTORE_B64" | base64 --decode > "$keydir/upload.keystore"
unset PLAY_UPLOAD_KEYSTORE_B64
bundle="$RUNNER_TEMP/pocketroar-signed-release.aab"
[[ ! -e "$bundle" ]]
jarsigner -keystore "$keydir/upload.keystore" -storepass:env PLAY_UPLOAD_STORE_PASSWORD -keypass:env PLAY_UPLOAD_KEY_PASSWORD \
 -signedjar "$bundle" app/build/outputs/bundle/release/app-release.aab "$PLAY_UPLOAD_KEY_ALIAS"
# Verify against the exact upload keystore, no relaxed signature acceptance.
jarsigner -verify -strict -keystore "$keydir/upload.keystore" -storepass:env PLAY_UPLOAD_STORE_PASSWORD "$bundle" "$PLAY_UPLOAD_KEY_ALIAS" >/dev/null
cert=$(LC_ALL=C keytool -printcert -jarfile "$bundle" | sed -nE 's/^[[:space:]]*SHA256:[[:space:]]*([0-9A-Fa-f:]+)[[:space:]]*$/\1/p' | tr -d ':' | tr '[:upper:]' '[:lower:]')
[[ "$cert" == "${PLAY_UPLOAD_CERT_SHA256,,}" ]]
java -jar "$RUNNER_TEMP/pocketroar-bundletool-1.18.3.jar" validate --bundle="$bundle"
java -jar "$RUNNER_TEMP/pocketroar-bundletool-1.18.3.jar" dump manifest --bundle="$bundle" --module=base > "$RUNNER_TEMP/pocketroar-signed-manifest.xml"
sha256sum "$bundle" | cut -d ' ' -f1 > "$RUNNER_TEMP/pocketroar-signed-aab.sha256"
