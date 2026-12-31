#!/usr/bin/env bash
# Publishes an APK as stackfall.apk in a release of its own, tag build-<run number>, and makes that
# the latest release. Nothing that works is touched before the new release is public (#237).
#
#   bash tools/publish_release.sh apk/app-release.apk
#
# Needs gh, GH_TOKEN (contents: write), GH_REPO, GITHUB_SHA (the commit the APK was built from) and
# GITHUB_RUN_NUMBER, which orders the builds: a re-run of an old run never replaces a newer one.
# Renaming the workflow file restarts that number: every run would then find a "newer" build.
set -euo pipefail

apk=${1:?usage: publish_release.sh <apk>}
: "${GH_REPO:?}" "${GITHUB_SHA:?}" "${GITHUB_RUN_NUMBER:?}"
tag=build-$GITHUB_RUN_NUMBER
short=${GITHUB_SHA:0:7}

gh() { timeout 60 gh "$@"; }

retry() {
  local attempt
  for attempt in 1 2 3 4; do
    if "$@"; then return 0; fi
    echo "publish_release: attempt $attempt of 4 failed: $*" >&2
    if ((attempt < 4)); then sleep $((attempt * ${PUBLISH_RETRY_DELAY:-5})); fi
  done
  return 1
}

# One line per release, drafts too: "<tag> <is draft> <is latest>".
read_releases() {
  releases=$(gh release list --limit 100 --json tagName,isDraft,isLatest \
    --jq '.[] | "\(.tagName) \(.isDraft) \(.isLatest)"')
}

# A draft with the APK, which nobody sees yet. An earlier attempt may have left a partial one.
draft() {
  read_releases || return 1
  if grep -q "^$tag true " <<< "$releases"; then gh release delete "$tag" --yes || return 1; fi
  gh release create "$tag" "$work/stackfall.apk" --draft --target "$GITHUB_SHA" \
    --title "Build $short" --notes "Build of $short, $(date -u +%Y-%m-%d)"
}

# A stale list could hide a partial draft under the same tag: never publish one without the APK.
holds_apk() {
  local found
  found=$(gh release view "$tag" --json assets \
    --jq '.assets[] | select(.name == "stackfall.apk" and .state == "uploaded" and .size > 0) | .name') &&
    [ -n "$found" ]
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$apk" "$work/stackfall.apk"

retry read_releases
if awk -v run="$GITHUB_RUN_NUMBER" '$2 == "false" && sub(/^build-/, "", $1) && $1 + 0 > run + 0 { newer = 1 }
    END { exit !newer }' <<< "$releases"; then
  echo "publish_release: a newer build than $short is published, nothing to do"
  exit 0
fi
# Already published: an earlier attempt of this run got that far.
if ! grep -q "^$tag false " <<< "$releases"; then retry draft; fi
retry holds_apk
retry gh release edit "$tag" --draft=false --latest
echo "publish_release: published the build of $short as $tag"

# Best effort from here on. Delete all but the newest three builds, the drafts of earlier runs and the
# old rolling release "latest", never the release that is marked latest.
if ! retry read_releases; then
  echo "::warning::old releases were not cleaned up"
  exit 0
fi
stale=$(sort -t- -k2,2nr <<< "$releases" | awk -v run="$GITHUB_RUN_NUMBER" '
  $1 ~ /^build-/ && $2 == "false" { if (++published > 3 && $3 == "false") print $1, $2 }
  $1 ~ /^build-/ && $2 == "true" { if (substr($1, 7) + 0 < run + 0) print $1, $2 }
  $1 == "latest" && $3 == "false" { print $1, $2 }')
while read -r old is_draft; do
  [ -n "$old" ] || continue
  # A draft has no tag yet.
  if [ "$is_draft" = true ]; then with_tag=(); else with_tag=(--cleanup-tag); fi
  retry gh release delete "$old" --yes "${with_tag[@]}" || echo "::warning::could not delete release $old"
done <<< "$stale"
