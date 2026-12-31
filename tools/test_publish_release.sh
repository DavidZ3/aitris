#!/usr/bin/env bash
# Tests tools/publish_release.sh against a fake gh. A release is a file "<is draft> <APK content>",
# a tag is a file under tags/.
# After every change the fake makes, the download that users get must still be complete.
#
#   bash tools/test_publish_release.sh
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT
export FAKE=$root/github

mkdir "$root/bin"
cat > "$root/bin/gh" <<'FAKE_GH'
#!/usr/bin/env bash
# Call number $FAIL_AT fails once; with $DOWN=1 every later call fails too. With $LATE=1 the change
# happens and then the error is reported. With $NOT_LATEST=1 publishing does not move "latest", with
# $EMPTY_APK=1 the upload leaves an empty file and reports success.
command=$2 tag=${3:-}
read -r n < "$FAKE/calls"
n=$((n + 1))
echo $n > "$FAKE/calls"
echo "$command $tag ${*:4}" >> "$FAKE/log"
failing=
if [ "$n" = "${FAIL_AT:-0}" ] || { [ -n "${DOWN:-}" ] && [ "$n" -gt "${FAIL_AT:-0}" ]; }; then failing=1; fi
if [ -n "$failing" ] && [ -z "${LATE:-}" ]; then
  # A failed upload can leave a draft without the file.
  if [ "$command" = create ]; then echo "true -" > "$FAKE/releases/$tag"; fi
  exit 1
fi
file=$FAKE/releases/$tag
case $command in
  list)
    for f in "$FAKE"/releases/*; do
      [ -e "$f" ] || continue
      read -r draft _ < "$f"
      latest=false
      [ "${f##*/}" != "$(cat "$FAKE/latest")" ] || latest=true
      echo "${f##*/} $draft $latest"
    done ;;
  create)
    # gh refuses a second release for a tag only when it is published; the script must not make two.
    [ ! -e "$file" ] || { echo duplicate >> "$FAKE/violations"; exit 1; }
    # Without --draft the release is public before anyone has checked it.
    [[ " $* " == *" --draft "* ]] || { echo "published by create" >> "$FAKE/violations"; exit 1; }
    content=$(cat "$4")
    [ -z "${EMPTY_APK:-}" ] || content=-
    echo "true $content" > "$file" ;;
  view)
    [ -e "$file" ] || exit 1
    read -r _ content < "$file"
    size=${#content}
    [ "$content" != - ] || size=0
    filter=
    while [ $# -gt 0 ]; do [ "$1" != --jq ] || filter=$2; shift; done
    echo '{"assets":[{"name":"stackfall.apk","state":"uploaded","size":'"$size"'}]}' | jq -r "$filter" | tr -d '\r' ;;
  edit)
    [ -e "$file" ] || exit 1
    read -r _ content < "$file"
    echo "false $content" > "$file"
    touch "$FAKE/tags/$tag"
    [ -n "${NOT_LATEST:-}" ] || [[ " $* " != *" --latest "* ]] || echo "$tag" > "$FAKE/latest" ;;
  delete)
    [ -e "$file" ] || exit 1
    rm "$file"
    [[ " $* " != *" --cleanup-tag "* ]] || rm "$FAKE/tags/$tag" ;;
esac
# The download: the latest release, or the old rolling one as long as there is no latest.
served=$(cat "$FAKE/latest")
read -r draft content < "$FAKE/releases/${served:-latest}" 2> /dev/null || draft=gone
[ "$draft" = false ] && [ "$content" != - ] || echo "after '$command $tag' the download is broken" >> "$FAKE/violations"
[ -z "$failing" ]
FAKE_GH
chmod +x "$root/bin/gh"

failures=0
case_name=
not_ok() { echo "FAIL [$case_name]: $1"; sed 's/^/    /' "$FAKE/log" "$FAKE/out" | tail -n 8; failures=$((failures + 1)); }

# "rolling": only the old release "latest". "builds": the given runs (1 to 4) are published, the last
# is the latest, and the run after it left a draft behind.
setup() {
  local n last
  case_name="$1: $2"
  rm -rf "$FAKE"
  mkdir -p "$FAKE/releases" "$FAKE/tags"
  : > "$FAKE/violations"
  : > "$FAKE/log"
  : > "$FAKE/latest"
  if [ "$1" = rolling ]; then
    echo "false old" > "$FAKE/releases/latest"
    touch "$FAKE/tags/latest"
  else
    for n in ${3:-1 2 3 4}; do
      echo "false old" > "$FAKE/releases/build-$n"
      touch "$FAKE/tags/build-$n"
      last=$n
    done
    echo "true -" > "$FAKE/releases/build-$((last + 1))"
    echo "build-$last" > "$FAKE/latest"
  fi
}

# publish <run number> [NAME=value...]: the exit code of the script.
publish() {
  local run=$1
  shift
  echo "new$run" > "$root/app.apk"
  echo 0 > "$FAKE/calls"
  env "$@" PATH="$root/bin:$PATH" GH_REPO=owner/repo GITHUB_SHA=abcdef0123 GITHUB_RUN_NUMBER="$run" \
    PUBLISH_RETRY_DELAY=0 bash "$here/publish_release.sh" "$root/app.apk" > "$FAKE/out" 2>&1
}

releases() { echo $(ls "$FAKE/releases" | sort -V); }
# Every published release has a tag, and no tag is left without one.
check_tags() {
  local published
  published=$(cd "$FAKE/releases" && grep -l '^false' -- * | sort -V)
  [ "$(ls "$FAKE/tags" | sort -V)" = "$published" ] || not_ok "tags are '$(echo $(ls "$FAKE/tags"))'"
}
check_safe() { [ ! -s "$FAKE/violations" ] || not_ok "$(cat "$FAKE/violations")"; }
# check <latest> <all releases>
check() {
  [ "$(cat "$FAKE/latest")" = "$1" ] || not_ok "latest is '$(cat "$FAKE/latest")', not '$1'"
  [ "$(releases)" = "$2" ] || not_ok "releases are '$(releases)', not '$2'"
  [ -z "$1" ] || [ "$(cat "$FAKE/releases/$1")" = "false new${1#build-}" ] || [ "$1" = build-4 ] ||
    not_ok "$1 holds '$(cat "$FAKE/releases/$1")'"
  check_tags
  check_safe
}

for start in rolling builds; do
  if [ $start = rolling ]; then before="" kept="build-6"; else before=build-4 kept="build-3 build-4 build-6"; fi
  setup $start success
  publish 6 || not_ok "exit $?"
  check build-6 "$kept"
  calls=$(cat "$FAKE/calls")
  publishing=$(grep -n '^edit ' "$FAKE/log" | cut -d: -f1)
  initial=$(setup $start x && releases)

  for ((n = 1; n <= calls; n++)); do
    setup $start "call $n fails once"
    publish 6 FAIL_AT=$n || not_ok "exit $?"
    # A cleanup that already happened or a list that is read again changes nothing in the result.
    check build-6 "$kept"

    for late in "" 1; do
      setup $start "down from call $n${late:+, after the change}"
      status=0
      publish 6 FAIL_AT=$n DOWN=1 LATE=$late || status=$?
      if ((n <= publishing)); then
        [ $status != 0 ] || not_ok "green although nothing could be published"
        if ((n < publishing)) || [ -z "$late" ]; then
          [ "$(cat "$FAKE/latest")" = "$before" ] || not_ok "latest moved"
          for old in $initial; do
            [ "$old" = build-5 ] || [ "$(cat "$FAKE/releases/$old")" = "false old" ] || not_ok "$old was touched"
          done
        fi
      else
        [ $status = 0 ] || not_ok "red although the new build is published"
        [ "$(cat "$FAKE/latest")" = build-6 ] || not_ok "the new build is not the latest"
        grep -q '::warning::' "$FAKE/out" || [ -n "$late" ] || not_ok "no warning"
      fi
      check_safe
      publish 6 || not_ok "the next attempt: exit $?"
      [ "$(cat "$FAKE/latest")" = build-6 ] || not_ok "the next attempt did not publish"
      check_safe
    done
  done
done

setup builds "two pushes"
publish 6 && publish 7 || not_ok "exit $?"
check build-7 "build-4 build-6 build-7"

setup builds "re-run of an older run"
publish 7 && publish 6 || not_ok "exit $?"
check build-7 "build-3 build-4 build-7"

setup builds "the draft of a newer run stays"
echo "true -" > "$FAKE/releases/build-9"
publish 6 || not_ok "exit $?"
check build-6 "build-3 build-4 build-6 build-9"

setup builds "the latest release is never deleted"
echo build-1 > "$FAKE/latest"
publish 6 NOT_LATEST=1 || not_ok "exit $?"
[ -e "$FAKE/releases/build-1" ] || not_ok "deleted the latest release"
check_safe

setup builds "from one digit to two" "7 8 9"
publish 10 || not_ok "exit $?"
check build-10 "build-8 build-9 build-10"
publish 9 || not_ok "exit $?"
check build-10 "build-8 build-9 build-10"

setup builds "from two digits to three" "9 10 98"
publish 100 || not_ok "exit $?"
check build-100 "build-10 build-98 build-100"

setup builds "an upload that left an empty file"
if publish 6 EMPTY_APK=1; then not_ok "green"; fi
[ "$(cat "$FAKE/latest")" = build-4 ] || not_ok "latest moved"
[ "$(cat "$FAKE/releases/build-6")" = "true -" ] || not_ok "the empty draft was published"
check_safe

if [ "$failures" != 0 ]; then echo "$failures failures"; exit 1; fi
echo "publish_release tests passed"
