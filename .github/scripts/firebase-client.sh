#!/usr/bin/env bash
set -euo pipefail

# A checked-in Android client takes precedence over the optional Actions secret.
file=${1:-app/google-services.json}
if [[ $# -eq 0 && -f google-services.json ]]; then
  if [[ -f "$file" ]]; then
    echo "::error::Keep only one google-services.json, preferably in app/."
    exit 1
  fi
  cp google-services.json "$file"
elif [[ ! -f "$file" && -n "${GOOGLE_SERVICES_JSON:-}" ]]; then
  printf '%s' "$GOOGLE_SERVICES_JSON" > "$file"
fi
unset GOOGLE_SERVICES_JSON
if [[ ! -f "$file" ]]; then
  echo 'configured=false' >> "$GITHUB_OUTPUT"
  exit 0
fi
if ! jq -es '
  length == 1 and (.[0] |
    ([.. | objects | select(has("private_key") or .type == "service_account")] | length == 0) and
    (.project_info.project_id | type == "string" and length > 0) and
    (.project_info.project_number | tostring | test("^[0-9]+$")) and
    any(.client[]; .client_info.android_client_info.package_name == "com.neoxr.notify"
      and (.client_info.mobilesdk_app_id | type == "string" and length > 0)
      and any(.api_key[]; .current_key | type == "string" and length > 0))
  )' "$file" >/dev/null 2>&1; then
  echo "::error::Expected Firebase Android client JSON for com.neoxr.notify. Never commit an Admin SDK private key."
  exit 1
fi
echo 'configured=true' >> "$GITHUB_OUTPUT"
