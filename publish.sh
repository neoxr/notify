#!/usr/bin/env bash
# First stable release from a clone of your own GitHub repository.
set +x
set -euo pipefail
umask 077
cd "$(dirname "$0")"

fail() { printf 'Error: %s\n' "$*" >&2; exit 1; }
for cmd in git gh jq openssl keytool base64; do
  command -v "$cmd" >/dev/null || fail "Install $cmd first (keytool comes with JDK 17)."
done

# Bind all GitHub operations to the push destination, never gh's upstream default.
url=$(git remote get-url --push origin)
[[ "$url" =~ ^(https://github\.com/|git@github\.com:|ssh://git@github\.com/)([a-zA-Z0-9_-]+/[a-zA-Z0-9_.-]+)$ ]] ||
  fail 'Use a GitHub HTTPS or SSH origin without embedded credentials.'
repo=${BASH_REMATCH[2]%.git}
export GH_HOST=github.com
info=$(gh api "repos/$repo")
[[ $(jq -r '.permissions.admin' <<<"$info") == true ]] || fail 'Clone your own fork with admin access.'
branch=$(jq -r '.default_branch' <<<"$info")
[[ $(git branch --show-current) == "$branch" ]] || fail "Switch to $branch first."
git fetch origin "$branch"
[[ $(git rev-parse HEAD) == "$(git rev-parse FETCH_HEAD)" ]] ||
  fail "Start from the latest origin/$branch without unpushed commits."
[[ $(gh api "repos/$repo/actions/permissions" --jq '.enabled') == true ]] ||
  fail 'Enable GitHub Actions in your fork first.'

client=app/google-services.json
if [[ -f google-services.json ]]; then
  [[ ! -e "$client" ]] || fail 'Keep only one google-services.json.'
  client=google-services.json
fi
[[ -f "$client" && ! -L "$client" ]] || fail 'Add the Android client file app/google-services.json.'
# Validate without moving or staging unrelated files.
GOOGLE_SERVICES_JSON='' GITHUB_OUTPUT=/dev/null bash .github/scripts/firebase-client.sh "$client"
printf 'Publishing %s to %s (%s)\n' "$client" "$repo" "$branch"

secret=$(gh api --paginate "repos/$repo/actions/secrets" --jq '.secrets[] | select(.name=="NOTIFY_SIGNING") | .name')
pin=$(gh api --paginate "repos/$repo/actions/variables" --jq '.variables[] | select(.name=="SIGNING_CERT_SHA256") | .value')
backup="$HOME/.notify-signing/$repo"
key="$backup/notify.p12"
pass="$backup/password.txt"

if [[ -n "$secret" ]]; then
  [[ -n "$pin" ]] || fail 'Signing secret already exists. Restore its SIGNING_CERT_SHA256 variable.'
  echo 'Keeping the existing GitHub signing configuration.'
else
  # Never replace a distribution key when its owner has lost the local copy.
  if [[ ! -e "$key" && ! -e "$pass" ]]; then
    [[ -z "$pin" ]] || fail 'Restore the original keystore from backup.'
    stable=$(gh api --paginate "repos/$repo/releases" --jq '.[] | select(.draft==false and .prerelease==false) | .tag_name')
    [[ -z "$stable" ]] || fail 'Stable releases exist. Restore their original signing key.'
    mkdir -p "$(dirname "$backup")"
    mkdir "$backup" || fail "Check the existing backup at $backup."
    openssl rand -hex 32 > "$pass"
    keytool -genkeypair -alias notify -keyalg RSA -keysize 3072 -validity 10000 \
      -storetype PKCS12 -keystore "$key" -storepass:file "$pass" -dname 'CN=Notify' -noprompt
  fi
  [[ -s "$key" && -s "$pass" ]] || fail "Incomplete signing backup at $backup."
  cert=$(keytool -exportcert -keystore "$key" -storepass:file "$pass" -alias notify |
    openssl dgst -sha256 -r | cut -d' ' -f1)
  [[ "$cert" =~ ^[a-f0-9]{64}$ ]] || fail 'Could not read the certificate.'
  if [[ -z "$pin" ]]; then
    # Create only. A second concurrent setup must not replace the first certificate.
    gh api --method POST "repos/$repo/actions/variables" -f name=SIGNING_CERT_SHA256 -f value="$cert" --silent
  else
    [[ "$(printf '%s' "$pin" | tr -d ':' | tr 'A-F' 'a-f')" == "$cert" ]] ||
      fail 'Local key does not match the repository certificate.'
  fi
  { printf '%s:' "$(cat "$pass")"; base64 < "$key" | tr -d '\r\n'; } |
    gh secret set NOTIFY_SIGNING --repo "$repo"
  printf 'Keep a private backup of %s (keystore and password).\n' "$backup"
fi

git add -- "$client"
if git diff --cached --quiet -- "$client"; then
  gh workflow run build.yml --repo "$repo" --ref "$branch"
else
  git commit --only -m 'Configure Notify Android Firebase client' -- "$client"
  git push origin "HEAD:refs/heads/$branch"
fi
printf 'Track the build at https://github.com/%s/actions\n' "$repo"
