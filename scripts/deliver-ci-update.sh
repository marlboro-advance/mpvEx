#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
set -euo pipefail

updates_repo=Riteshp2001/mpvRx-updates
transfer_tag="ci-transfer-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT"
release_tag="ci-$CI_UPDATE_CODE"
if [[ "$SOURCE_SHA" != "$GITHUB_SHA" ]]; then
  release_tag+=-rollback
fi

: "${UPDATES_DEPLOY_KEY:?The CI publication environment needs its updates repository deploy key}"
scratch=$(mktemp -d "$RUNNER_TEMP/mpvrx-update.XXXXXX")
trap 'rm -rf -- "$scratch"' EXIT

printf '%s\n' "$UPDATES_DEPLOY_KEY" > "$scratch/identity"
unset UPDATES_DEPLOY_KEY
chmod 600 "$scratch/identity"
if ! ssh-keygen -y -P '' -f "$scratch/identity" >/dev/null 2>&1; then
  echo "::error::UPDATES_DEPLOY_KEY must be a readable SSH private key with no passphrase"
  exit 1
fi
printf '%s\n' 'github.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl' > "$scratch/known_hosts"
export GIT_SSH_COMMAND="ssh -i '$scratch/identity' -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o UserKnownHostsFile='$scratch/known_hosts' -o BatchMode=yes"
git clone --branch main --depth 1 "git@github.com:$updates_repo.git" "$scratch/updates"

apkanalyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
apksigner="$ANDROID_HOME/build-tools/34.0.0/apksigner"
test -x "$apkanalyzer"
test -x "$apksigner"
mkdir "$scratch/assets"

stage_apk() {
  local variant=$1 file=$2 abi_code=$3 output expected
  expected=$((CI_UPDATE_CODE * 10 + abi_code))
  test -s "$file"
  "$apksigner" verify "$file"
  if [[ "$("$apkanalyzer" manifest application-id "$file")" != app.gyrolet.mpvrx ||
        "$("$apkanalyzer" manifest version-code "$file")" != "$expected" ||
        "$("$apkanalyzer" manifest version-name "$file")" != "$SOURCE_VERSION" ]]; then
    echo "::error::Unexpected package ID or version in $file (expected $SOURCE_VERSION, code $expected)"
    exit 1
  fi
  output="$scratch/assets/mpvRx-$variant-$release_tag.apk"
  cp "$file" "$output"
}

stage_apk universal ci-apks/app-standard-universal-release.apk 0
stage_apk armeabi-v7a ci-apks/app-standard-armeabi-v7a-release.apk 1
stage_apk arm64-v8a ci-apks/app-standard-arm64-v8a-release.apk 2
stage_apk x86 ci-apks/app-standard-x86-release.apk 3
stage_apk x86_64 ci-apks/app-standard-x86_64-release.apk 4
stage_apk fongmi ci-apks/app-fongmi-universal-release.apk 0
stage_apk no-vulkan ci-apks/app-noVulkan-universal-release.apk 0
(
  cd "$scratch/assets"
  sha256sum ./*.apk > checksums.txt
)
checksum=$(sha256sum "$scratch/assets/checksums.txt" | cut -d ' ' -f 1)

# The source repository's token cannot publish in another repository. Transfer
# only public, already-signed APKs; the target's own workflow creates the release.
gh release create "$transfer_tag" --target "$GITHUB_SHA" --prerelease --latest=false \
  --title "CI transfer $GITHUB_RUN_ID/$GITHUB_RUN_ATTEMPT" \
  --notes "Temporary signed APK transfer to https://github.com/$updates_repo." \
  "$scratch/assets/"*

jq -n --arg transfer "$transfer_tag" --arg tag "$release_tag" \
  --arg sha "$SOURCE_SHA" --arg version "$SOURCE_VERSION" --arg checksum "$checksum" \
  '{transfer: $transfer, tag: $tag, sha: $sha, version: $version, checksum: $checksum}' \
  > "$scratch/updates/delivery.json"
git -C "$scratch/updates" add delivery.json
git -C "$scratch/updates" -c user.name='github-actions[bot]' \
  -c user.email='41898282+github-actions[bot]@users.noreply.github.com' \
  commit -m "Deliver $release_tag from ${SOURCE_SHA:0:8}"
git -C "$scratch/updates" push origin HEAD:main
rm -f -- "$scratch/identity"

# Keep the transfer available for retries until the mirror publishes it or a newer build.
for _ in {1..90}; do
  redirect=$(curl -fsSI -o /dev/null -w '%{redirect_url}' "https://github.com/$updates_repo/releases/latest" || true)
  latest=${redirect##*/}
  if [[ "$latest" =~ ^ci-([0-9]+)(-rollback)?$ ]] && (( BASH_REMATCH[1] >= CI_UPDATE_CODE )); then
    gh release delete "$transfer_tag" --cleanup-tag --yes
    exit 0
  fi
  sleep 10
done
echo "::error::mpvRx-updates did not publish $release_tag in time; the transfer is available for a retry"
exit 1
