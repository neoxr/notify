#!/usr/bin/env bash
set -euo pipefail
tools="$ANDROID_HOME/build-tools/34.0.0"
apk=$1
version=$2
code=$3
cert=$(printf '%s' "${SIGNING_CERT_SHA256:?Set SIGNING_CERT_SHA256}" | tr -d ':' )
[[ "$cert" =~ ^[a-fA-F0-9]{64}$ ]]
"$tools/apksigner" verify --verbose --print-certs "$apk" | grep -iF "Signer #1 certificate SHA-256 digest: $cert"
"$tools/aapt" dump badging "$apk" | grep -F "package: name='com.zlyvo.notify' versionCode='$code' versionName='$version'"
