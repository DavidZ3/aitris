#!/usr/bin/env bash
# Publishes an APK as stackfall.apk in the rolling "latest" prerelease without ever removing the
# download that is there before the new one is up (#237).
#
#   bash tools/publish_release.sh apk/app-release.apk
#
# Needs gh, GH_TOKEN (contents: write), GH_REPO (owner/name) and GITHUB_SHA (the commit the APK was
# built from). PUBLISH_RETRY_DELAY is the pause in seconds, which grows with each attempt.
#
# Order: upload under another name, say so in the notes, swap the names, move the tag, write the
# final notes, remove the old file. Every step reads what is there before it acts, so it can be
# retried, and a later run finishes what a stopped one left.
#
# `gh release upload --clobber` is not used: it deletes the old file before it uploads.
set -euo pipefail

TAG=latest
NAME=stackfall.apk
NEW=stackfall-new.apk
PREVIOUS=stackfall-previous.apk
ATTEMPTS=4
DELAY=${PUBLISH_RETRY_DELAY:-5}

die() { echo "publish_release: $1" >&2; exit 1; }

apk=${1:?usage: publish_release.sh <apk>}
[ -f "$apk" ] || die "no such file: $apk"
: "${GH_REPO:?}" "${GITHUB_SHA:?}"
short=${GITHUB_SHA:0:7}

# A call that hangs must not use up the job's time.
call() { timeout 120 gh "$@"; }

# Runs a step until it succeeds. The steps run inside `if`, where `set -e` is off, so each of them
# returns its own failures.
retry() {
  local attempt
  for ((attempt = 1; attempt <= ATTEMPTS; attempt++)); do
    if "$@"; then return 0; fi
    echo "publish_release: '$*' failed (attempt $attempt of $ATTEMPTS)" >&2
    if ((attempt < ATTEMPTS)); then sleep $((DELAY * attempt)); fi
  done
  die "giving up on '$*'"
}

# Reads the release of the tag, drafts too, into $release ("<id> <draft>", empty if there is none)
# and $assets (lines of "<id> <name> <state> <label>", tab separated). A published release wins.
read_release() {
  local all id
  all=$(call api "repos/$GH_REPO/releases?per_page=100" --paginate --jq \
    ".[] | select(.tag_name == \"$TAG\") | \"release\t\(.id)\t\(.draft)\",
      (.id as \$r | .assets[] | \"asset\t\(\$r)\t\(.id)\t\(.name)\t\(.state)\t\(.label // \"\")\")") || return 1
  release=$(awk -F'\t' '$1 == "release" { if ($3 == "false") { print $2 " " $3; found = 1; exit }
    if (first == "") first = $2 " " $3 } END { if (!found && first != "") print first }' <<< "$all")
  id=${release%% *}
  assets=$(awk -F'\t' -v r="$id" '$1 == "asset" && $2 == r { print $3 "\t" $4 "\t" $5 "\t" $6 }' <<< "$all")
}

asset_id() { awk -F'\t' -v n="$1" '$2 == n { print $1; exit }' <<< "$assets"; }
# The id of a file that was uploaded completely.
good_id() { awk -F'\t' -v n="$1" '$2 == n && $3 == "uploaded" { print $1; exit }' <<< "$assets"; }
# The commit in the label of a file, empty for a file without one.
built_from() { awk -F'\t' -v n="$1" '$2 == n { print $4; exit }' <<< "$assets" | sed -n 's/.*build \([0-9a-f]\{7,40\}\).*/\1/p'; }

rename_asset() { call api --method PATCH "repos/$GH_REPO/releases/assets/$1" -f name="$2" > /dev/null; }

delete_asset() {
  local id
  id=$(asset_id "$1")
  [ -z "$id" ] || call api --method DELETE "repos/$GH_REPO/releases/assets/$id" > /dev/null
}

read_tag() {
  tag_commit=$(call api "repos/$GH_REPO/git/matching-refs/tags/$TAG" \
    --jq ".[] | select(.ref == \"refs/tags/$TAG\") | .object.sha") || return 1
}

# Puts the old file back under its name if a stopped run left it under the other one.
restore() {
  read_release || return 1
  if [ -z "$(good_id "$NAME")" ] && [ -n "$(good_id "$PREVIOUS")" ]; then
    delete_asset "$NAME" || return 1
    rename_asset "$(good_id "$PREVIOUS")" "$NAME" || return 1
  fi
}

# Sets $newer to the published commit if it is newer than ours (a re-run of an old run), so that an
# old build never replaces a newer one. The label and the tag can differ after a stopped run.
find_newer() {
  local commit status
  newer=
  read_release || return 1
  read_tag || return 1
  [ "${release##* }" = false ] && [ -n "$(good_id "$NAME")" ] || return 0
  for commit in $(built_from "$NAME") $tag_commit; do
    status=$(call api "repos/$GH_REPO/compare/$commit...$GITHUB_SHA" --jq .status) || return 1
    if [ "$status" = behind ]; then newer=$commit; fi
  done
}

# A draft, so that nobody sees a release without a file.
ensure_release() {
  read_release || return 1
  [ -n "$release" ] ||
    call release create "$TAG" --draft --prerelease --title "Latest build" \
      --notes "Build of $short is being uploaded." --target "$GITHUB_SHA" > /dev/null
}

upload() {
  read_release || return 1
  # A failed upload can leave a broken file that blocks the name.
  delete_asset "$NEW" || return 1
  call release upload "$TAG" "$work/$NEW#$NAME, build $short" || return 1
  read_release || return 1
  [ -n "$(good_id "$NEW")" ]
}

# Until the final notes are written, the file may be the old or the new one: say how to tell.
announce() {
  local old
  read_release || return 1
  read_tag || return 1
  [ -n "$(good_id "$NAME")" ] || return 0
  old=$(built_from "$NAME")
  old=${old:-${tag_commit:0:7}}
  [ "$old" != "$short" ] || return 0
  call release edit "$TAG" --notes "Publishing the build of $short. A file listed as \"$NAME, build $short\" is that build. Any other file is the previous build${old:+, $old}." > /dev/null
}

# Two assets cannot share a name, so the old one steps aside first. The direct link is missing only
# between the two renames, and both files stay on the release page.
swap() {
  local new old
  read_release || return 1
  new=$(good_id "$NEW")
  if [ -z "$new" ]; then
    # An earlier attempt did it, although it reported a failure.
    [ -n "$(good_id "$NAME")" ] && [ "$(built_from "$NAME")" = "$short" ]
    return
  fi
  old=$(asset_id "$NAME")
  if [ -n "$old" ]; then
    delete_asset "$PREVIOUS" || return 1
    rename_asset "$old" "$PREVIOUS" || return 1
  fi
  if ! rename_asset "$new" "$NAME"; then
    restore || true
    return 1
  fi
}

move_tag() {
  read_tag || return 1
  if [ -z "$tag_commit" ]; then
    call api --method POST "repos/$GH_REPO/git/refs" -f ref="refs/tags/$TAG" -f sha="$GITHUB_SHA" > /dev/null
  elif [ "$tag_commit" != "$GITHUB_SHA" ]; then
    call api --method PATCH "repos/$GH_REPO/git/refs/tags/$TAG" -f sha="$GITHUB_SHA" -F force=true > /dev/null
  fi
}

publish() {
  call release edit "$TAG" --draft=false --prerelease --title "Latest build" \
    --notes "Build of $short, $(date -u +%Y-%m-%d)" > /dev/null
}

remove_previous() {
  read_release || return 1
  delete_asset "$PREVIOUS"
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$apk" "$work/$NEW"

retry restore
retry find_newer
if [ -n "$newer" ]; then
  echo "publish_release: $newer is published and newer than $short, nothing to do"
  exit 0
fi
retry ensure_release
retry upload
retry announce
retry swap
retry move_tag
retry publish
# The new download is up: a file left over is not worth a red run, the next run removes it.
(retry remove_previous) || echo "::warning::$PREVIOUS is still in the release"
echo "publish_release: published the build of $short"
