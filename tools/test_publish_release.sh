#!/usr/bin/env bash
# Tests tools/publish_release.sh against a fake gh that keeps the release in a JSON file.
#
#   bash tools/test_publish_release.sh
#
# Needs jq. After every change the fake makes, it checks that a complete APK can still be downloaded
# from a published release and that the notes do not name the wrong commit.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT

# Commits in the order of history.
A=aaaaaaa000000000000000000000000000000000
B=bbbbbbb000000000000000000000000000000000
C=ccccccc000000000000000000000000000000000

mkdir "$root/bin"
cat > "$root/bin/gh" <<'FAKE'
#!/usr/bin/env bash
# Fake gh. $FAKE is the state directory. $FAIL_OP (a name, or "any") fails $FAIL_TIMES calls of that
# operation, after skipping $FAIL_SKIP of them. With $FAIL_LATE the change happens, then the error.
set -euo pipefail
state=$FAKE/state.json

method=GET path= filter=. notes= draft= file= target= declare_fields=()
if [ "$1" = api ]; then
  shift
  while [ $# -gt 0 ]; do
    case $1 in
      --method) method=$2; shift 2 ;;
      --jq) filter=$2; shift 2 ;;
      -f|-F) declare_fields+=("$2"); shift 2 ;;
      --paginate) shift ;;
      *) path=$1; shift ;;
    esac
  done
  field() { local f; for f in "${declare_fields[@]}"; do [ "${f%%=*}" != "$1" ] || echo "${f#*=}"; done; }
  case "$method $path" in
    "GET "*/releases\?*) op=list ;;
    "GET "*/matching-refs/*) op=read-tag ;;
    "GET "*/compare/*) op=compare ;;
    "PATCH "*/releases/assets/*) op=rename-to-$(field name) ;;
    "DELETE "*/releases/assets/*) op=delete ;;
    "POST "*/git/refs) op=create-tag ;;
    "PATCH "*/git/refs/tags/latest) op=move-tag ;;
    *) echo "fake gh: unknown call $method $path" >&2; exit 2 ;;
  esac
else
  command=$2
  shift 3
  while [ $# -gt 0 ]; do
    case $1 in
      --notes) notes=$2; shift 2 ;;
      --draft=false) draft=false; shift ;;
      --target) target=$2; shift 2 ;;
      --title) shift 2 ;;
      --draft|--prerelease) shift ;;
      *) file=$1; shift ;;
    esac
  done
  case $command in
    create) op=create ;;
    upload) op=upload ;;
    edit) if [ "$draft" = false ]; then op=publish; else op=announce; fi ;;
  esac
fi

echo "$op" >> "$FAKE/calls"
failing=
if [ "${FAIL_OP:-}" = any ] || [ "${FAIL_OP:-}" = "$op" ]; then
  n=$(($(cat "$FAKE/matched" 2>/dev/null || echo 0) + 1))
  echo "$n" > "$FAKE/matched"
  if [ "$n" -gt "${FAIL_SKIP:-0}" ] && [ "$n" -le $((${FAIL_SKIP:-0} + ${FAIL_TIMES:-999})) ]; then failing=1; fi
fi
fail() { echo "HTTP 500 (fake, $op)" >&2; exit 1; }

# Every change goes through here and is checked.
change() {
  jq "$@" "$state" > "$state.tmp"
  mv "$state.tmp" "$state"
  jq -r '
    [.releases[] | select(.draft | not)] as $public
    | [$public[].assets[] | select(.state == "uploaded")] as $files
    | if .had and ($files | length) == 0 then "no download left" else empty end,
      ($public[] | .body as $body | .assets[] | select(.name == "stackfall.apk") | .content as $c
        | if ($body | startswith("Build of ")) and ($body | startswith("Build of " + $c) | not)
          then "notes \"\($body)\" over the build of \($c)" else empty end)
  ' "$state" >> "$FAKE/violations"
}

if [ -n "$failing" ]; then
  # A failed upload leaves a broken file behind, as GitHub sometimes does.
  if [ "$op" = upload ] && [ -z "${FAIL_LATE:-}" ]; then
    change '.next += 1 | .releases[0].assets += [{id: .next, name: "stackfall-new.apk", state: "starter", label: "", content: ""}]'
  fi
  [ -n "${FAIL_LATE:-}" ] || fail
fi

case $op in
  list) jq -r ".releases | $filter" "$state" ;;
  read-tag) jq -r "[.tag // empty | {ref: \"refs/tags/latest\", object: {sha: .}}] | $filter" "$state" ;;
  compare)
    pair=${path##*/}
    base=${pair%...*} head=${pair#*...}
    if [[ ${head:0:1} < ${base:0:1} ]]; then echo behind
    elif [[ ${head:0:1} > ${base:0:1} ]]; then echo ahead
    else echo identical; fi ;;
  create)
    [ "$(jq '.releases | length' "$state")" = 0 ] || { echo "already_exists" >&2; exit 1; }
    change --arg body "$notes" '.next += 1 | .releases = [{id: .next, tag_name: "latest", draft: true, body: $body, assets: []}]' ;;
  upload)
    label=${file#*#} file=${file%#*}
    name=${file##*/}
    jq -e --arg n "$name" '[.releases[0].assets[] | select(.name == $n)] | length == 0' "$state" > /dev/null ||
      { echo "already_exists" >&2; exit 1; }
    change --arg n "$name" --arg l "$label" --arg c "$(cat "$file")" \
      '.next += 1 | .releases[0].assets += [{id: .next, name: $n, state: "uploaded", label: $l, content: $c}]' ;;
  rename-to-*)
    name=${op#rename-to-} id=${path##*/}
    jq -e --arg n "$name" --argjson id "$id" \
      '[.releases[].assets[] | select(.name == $n and .id != $id)] | length == 0' "$state" > /dev/null ||
      { echo "already_exists" >&2; exit 1; }
    change --arg n "$name" --argjson id "$id" '(.releases[].assets[] | select(.id == $id)).name = $n' ;;
  delete) change --argjson id "${path##*/}" 'del(.releases[].assets[] | select(.id == $id))' ;;
  create-tag|move-tag) change --arg sha "$(field sha)" '.tag = $sha' ;;
  announce) change --arg body "$notes" '.releases[0].body = $body' ;;
  publish) change --arg body "$notes" '.releases[0] |= (.draft = false | .body = $body) | .had = true | .tag //= "from-publish"' ;;
esac
[ -z "$failing" ] || fail
FAKE
chmod +x "$root/bin/gh"

failures=0
case_name=
not_ok() { echo "FAIL [$case_name]: $1"; sed 's/^/    /' "$FAKE/log" | tail -n 8; failures=$((failures + 1)); }

# The starting state: "released" (the build of A, as the old workflow left it), "empty" or "tag-only".
setup() {
  case_name=$2
  FAKE=$root/case
  rm -rf "$FAKE"
  mkdir "$FAKE"
  : > "$FAKE/violations"
  case $1 in
    released) echo '{"next": 10, "had": true, "tag": "'$A'", "releases": [{"id": 1, "tag_name": "latest", "draft": false,
      "body": "Build of aaaaaaa, 2026-12-31", "assets": [{"id": 2, "name": "stackfall.apk", "state": "uploaded",
      "label": "", "content": "aaaaaaa"}]}]}' ;;
    empty) echo '{"next": 10, "had": false, "tag": null, "releases": []}' ;;
    tag-only) echo '{"next": 10, "had": false, "tag": "'$A'", "releases": []}' ;;
  esac > "$FAKE/state.json"
}

# publish <commit> [FAIL_...=...]: the exit code of the script.
publish() {
  local commit=$1
  shift
  echo "${commit:0:7}" > "$root/app-release.apk"
  rm -f "$FAKE/matched" "$FAKE/calls"
  env "$@" FAKE="$FAKE" PATH="$root/bin:$PATH" GH_REPO=owner/repo GITHUB_SHA="$commit" PUBLISH_RETRY_DELAY=0 \
    bash "$here/publish_release.sh" "$root/app-release.apk" > "$FAKE/log" 2>&1
}

check_safe() { [ ! -s "$FAKE/violations" ] || not_ok "$(sort -u "$FAKE/violations")"; }

# Exactly one file, built from the commit, named in the notes and the tag, and published.
check_published() {
  local short=${1:0:7} got
  got=$(jq -r '"\(.releases | length) \(.releases[0].draft) \(.tag[0:7]) \(.releases[0].body[0:16]) " +
    ([.releases[0].assets[] | "\(.name):\(.state):\(.content)"] | join(","))' "$FAKE/state.json")
  [ "$got" = "1 false $short Build of $short stackfall.apk:uploaded:$short" ] || not_ok "release is '$got'"
  check_safe
}

# A published file that works: under its own name, unless GitHub stayed down between the renames.
check_download() {
  jq -e '[.releases[] | select(.draft | not) | .assets[] | select(.state == "uploaded")] | length > 0' \
    "$FAKE/state.json" > /dev/null || not_ok "no download"
  check_safe
}

for start in released empty tag-only; do
  setup $start "$start, success"
  publish $B || not_ok "exit $?"
  check_published $B
done

setup released "two pushes"
publish $B && publish $C || not_ok "exit $?"
check_published $C
setup released "older run after the newer one"
publish $C && publish $B || not_ok "exit $?"
check_published $C
setup released "same commit again"
publish $B && publish $B || not_ok "exit $?"
check_published $B

# The operations of a normal run, on an existing release and on a missing one.
setup released "operations"
publish $B
ops=$(cat "$FAKE/calls")
total=$(wc -l < "$FAKE/calls")
setup empty "operations without a release"
publish $B
ops="$ops $(cat "$FAKE/calls")"
ops=$(tr ' ' '\n' <<< "$ops" | sort -u)
for wanted in list read-tag compare create upload announce rename-to-stackfall-previous.apk \
  rename-to-stackfall.apk create-tag move-tag publish delete; do
  grep -qx "$wanted" <<< "$ops" || { echo "FAIL: the test never saw '$wanted'"; failures=$((failures + 1)); }
done

for start in released empty tag-only; do
  for op in $ops; do
    for late in "" 1; do
      # One failure: a retry solves it.
      setup $start "$start, $op fails once${late:+ after the change}"
      publish $B FAIL_OP="$op" FAIL_TIMES=1 FAIL_LATE="$late" || not_ok "exit $?"
      check_published $B

      # It never works: a red run, the old download survives, and the next run finishes the work.
      setup $start "$start, $op always fails${late:+ after the change}"
      status=0
      publish $B FAIL_OP="$op" FAIL_LATE="$late" || status=$?
      # Removing the old file is not worth a red run once the new one is up. A call that did its work
      # and still reported an error may be found done by the next attempt: green, if all is in place.
      if grep -qx "$op" "$FAKE/calls" && [ "$op" != delete ]; then
        if [ "$status" = 0 ]; then
          [ -n "$late" ] || not_ok "green although $op failed"
          check_published $B
        fi
      fi
      if [ $start = released ]; then
        check_download
        if [ "$op" != rename-to-stackfall.apk ]; then
          jq -e '[.releases[0].assets[] | select(.name == "stackfall.apk")] | length == 1' "$FAKE/state.json" \
            > /dev/null || not_ok "nothing is named stackfall.apk"
        fi
      fi
      check_safe
      publish $B || not_ok "the next run: exit $?"
      check_published $B
    done
  done
done

# GitHub goes down at the nth call and stays down, which is also what a killed job leaves.
for ((skip = 0; skip < total; skip++)); do
  setup released "down from call $((skip + 1))"
  publish $B FAIL_OP=any FAIL_SKIP=$skip || true
  check_download
  cp "$FAKE/state.json" "$root/stopped.json"
  publish $B || not_ok "the next run: exit $?"
  check_published $B
  cp "$root/stopped.json" "$FAKE/state.json"
  case_name="$case_name, then a newer push"
  publish $C || not_ok "exit $?"
  check_published $C
done

# A run that stopped after the swap: the file is newer than the tag, and an older run must not win.
setup released "older run after a stopped newer one"
publish $C FAIL_OP=move-tag || true
publish $B || not_ok "exit $?"
jq -e '[.releases[0].assets[] | select(.name == "stackfall.apk" and .content == "ccccccc")] | length == 1' \
  "$FAKE/state.json" > /dev/null || not_ok "the older build replaced the newer one"
check_safe

if [ "$failures" != 0 ]; then echo "$failures failures"; exit 1; fi
echo "publish_release tests passed"
