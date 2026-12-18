#!/usr/bin/env bash
set -euo pipefail
umask 077
dir=app/build/outputs/apk/release
version=$(jq -er '.elements[0].versionName' "$dir/output-metadata.json")
code=$(jq -er '.elements[0].versionCode' "$dir/output-metadata.json")
[[ "$version" =~ ^[0-9]+(\.[0-9]+)+$ ]]
input="$dir/app-release-unsigned.apk"
name="Notify-v$version"
channel=none

if [[ "$PUBLISH" == true && ( -n "${NOTIFY_SIGNING:-}" || -n "${SIGNING_CERT_SHA256:-}" ) ]]; then
  # A partial or invalid permanent signing setup must never switch identities silently.
  : "${NOTIFY_SIGNING:?Missing NOTIFY_SIGNING secret}"
  : "${SIGNING_CERT_SHA256:?Missing SIGNING_CERT_SHA256 variable}"
  bash .github/sign-apk.sh "$input" "$name.apk" "$version" "$code"
  channel=stable
elif [[ "$PUBLISH" == true && "$FIREBASE_CONFIGURED" == true ]]; then
  channel=preview
  name="$name-preview"
  tmp=$(mktemp -d)
  trap 'rm -f "$tmp/preview.p12" "$tmp/pass"; rmdir "$tmp"' EXIT
  openssl rand -hex 32 > "$tmp/pass"
  keytool -genkeypair -alias preview -keyalg RSA -keysize 2048 -validity 3650 \
    -storetype PKCS12 -keystore "$tmp/preview.p12" -storepass:file "$tmp/pass" \
    -dname "CN=Notify Temporary Preview" -noprompt
  cert=$(keytool -exportcert -keystore "$tmp/preview.p12" -alias preview \
    -storepass:file "$tmp/pass" | sha256sum | cut -d' ' -f1)
  "$ANDROID_HOME/build-tools/34.0.0/apksigner" sign --ks "$tmp/preview.p12" \
    --ks-key-alias preview --ks-pass "file:$tmp/pass" --out "$name.apk" "$input"
  SIGNING_CERT_SHA256="$cert" bash .github/scripts/verify-apk.sh "$name.apk" "$version" "$code"
else
  name="$name-unsigned"
  cp "$input" "$name.apk"
fi
printf 'channel=%s\nname=%s\nversion=%s\n' "$channel" "$name" "$version" >> "$GITHUB_OUTPUT"
