#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${NOTIFY_SIGNING:?Set the private NOTIFY_SIGNING secret}"
temp=$(mktemp -d)
trap 'rm -f "$temp/key.p12" "$temp/pass" "$temp/signed.apk" "$temp/signed.apk.idsig"; rmdir "$temp"' EXIT

fail() {
  echo "::warning::$1" >&2
  exit 1
}

# The Notify release key uses the same password for the store and key.
bundle=$(printf '%s' "$NOTIFY_SIGNING" | tr -d '[:space:]')
unset NOTIFY_SIGNING
[[ "$bundle" == ?*:?* ]] || fail 'Expected password and Base64 PKCS12 data separated by a colon.'
printf '%s' "${bundle%%:*}" > "$temp/pass"
printf '%s' "${bundle#*:}" | base64 --decode > "$temp/key.p12" 2>/dev/null ||
  fail 'Invalid Base64 in NOTIFY_SIGNING. Regenerate it from the original PKCS12 file.'
unset bundle
keytool -list -storetype PKCS12 -keystore "$temp/key.p12" -alias notify \
  -storepass:file "$temp/pass" >/dev/null 2>&1 ||
  fail 'Cannot open Notify keystore. Check for truncated data, a wrong password or an incorrect alias.'

signer="$ANDROID_HOME/build-tools/34.0.0/apksigner"
"$signer" sign --ks "$temp/key.p12" --ks-pass "file:$temp/pass" --ks-key-alias notify \
  --out "$temp/signed.apk" "$1" 2>/dev/null || fail 'APK signing failed.'
bash "$(dirname "$0")/scripts/verify-apk.sh" "$temp/signed.apk" "$3" "$4" ||
  fail 'APK certificate, package or version mismatch.'
mv "$temp/signed.apk" "$2"
