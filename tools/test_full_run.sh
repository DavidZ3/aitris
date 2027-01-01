#!/usr/bin/env bash
# Tests for tools/full_run.sh with a fake adb and a fake Gradle, in a temporary copy of the repo:
# no device is touched. Usage: bash tools/test_full_run.sh
set -u
unset "${!EMU_@}" OWNER RUNS SECOND_SLOT_WAIT FULLRUN_TIMEOUT

src="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
failures=0
current=""

mkdir -p "$tmp/sdk/platform-tools" "$tmp/bin"
# A timeout that notes the limit of each call, then does what the real one does.
printf '#!/usr/bin/env bash\necho "$1 ${*:3}" >> "$FAKE/limits"\nexec "%s" "$@"\n' "$(command -v timeout)" > "$tmp/bin/timeout"
chmod +x "$tmp/bin/timeout"
# Files in $FAKE steer the fake: "list" and "half0"/"half1" are the am instrument output.
cat > "$tmp/sdk/platform-tools/adb" <<'FAKE_ADB'
#!/usr/bin/env bash
echo "$*" >> "$FAKE/calls"
serial="$2"
shift 2
case "$*" in
    uninstall*) ;;
    "shell pm list packages dev.stackfall") [ ! -f "$FAKE/stuck_package" ] || echo package:dev.stackfall ;;
    install*) [ -f "$FAKE/no_install" ] && echo Failure || echo Success ;;
    "shell am instrument -w -r -e log true "*) cat "$FAKE/list" ;;
    "shell am instrument "*)
        k=0
        [[ "$*" == *"shardIndex 1"* ]] && k=1
        [ -f "$FAKE/hang" ] && { echo $$ >> "$FAKE/hung"; exec sleep 60; }
        cat "$FAKE/half$k"
        [ ! -f "$FAKE/adb_fails$k" ] || { rm "$FAKE/adb_fails$k"; exit 1; } ;;  # once
    "shell am force-stop dev.stackfall") ;;
    "shell for s in window_animation transition_animation animator_duration; do settings put global \${s}_scale 1; done")
        echo "$serial $(ls -A "$FAKE/locks" | wc -l | tr -d ' ')" >> "$FAKE/restored" ;;
    *) echo "UNEXPECTED $*" >> "$FAKE/calls"; exit 1 ;;
esac
FAKE_ADB
chmod +x "$tmp/sdk/platform-tools/adb"

result() {  # $1 = test name, $2 = status code, $3 = stack
    local code
    for code in 1 $2; do
        printf 'INSTRUMENTATION_STATUS: class=dev.T\r\nINSTRUMENTATION_STATUS: test=%s\r\n' "$1"
        [ "$code" = 1 ] || [ -z "${3:-}" ] || printf 'INSTRUMENTATION_STATUS: stack=%b\r\n' "$3"
        printf 'INSTRUMENTATION_STATUS_CODE: %s\r\n' "$code"
    done
}
ok_end() { printf 'INSTRUMENTATION_RESULT: stream=\r\n\r\nOK (%s tests)\r\n\r\nINSTRUMENTATION_CODE: -1\r\n' "$1"; }
bad_end() { printf 'INSTRUMENTATION_RESULT: stream=\r\nFAILURES!!!\r\nINSTRUMENTATION_CODE: -1\r\n'; }

setup() {  # $1 = test name: a clean run of three tests, two in the first half
    current="$1"
    export FAKE="$tmp/$1"
    repo="$FAKE/repo"
    mkdir -p "$FAKE/locks" "$repo/tools" "$repo/app"
    : > "$FAKE/calls"
    cp "$src/full_run.sh" "$src/emulator_slot.sh" "$repo/tools/"
    echo '        testInstrumentationRunnerArguments["listener"] = "dev.Clear"' > "$repo/app/build.gradle.kts"
    cat > "$repo/gradlew" <<'FAKE_GRADLE'
#!/usr/bin/env bash
echo "$*" >> "$FAKE/gradle"
[ ! -f "$FAKE/build_fails" ] || exit 1
mkdir -p app/build/outputs/apk/debug app/build/outputs/apk/androidTest/debug
touch app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
FAKE_GRADLE
    chmod +x "$repo/gradlew"
    { result a 0; result b 0; result c 0; ok_end 3; } > "$FAKE/list"
    { result a 0; result b 0; ok_end 2; } > "$FAKE/half0"
    { result c 0; ok_end 1; } > "$FAKE/half1"
}
environment() {
    ${AS:-} env PATH="$tmp/bin:$PATH" ANDROID_SDK_ROOT="$tmp/sdk" EMU_LOCK_BASE="$FAKE/locks" EMU_SKIP_BOOT=1 EMU_POLL_SECONDS=1 \
        SECOND_SLOT_WAIT="${WAIT-0}" OWNER="${NAME-t}" "$@"
}
run() {  # sets $status and $out
    environment bash "$repo/tools/full_run.sh" > "$FAKE/out" 2>&1
    status=$?
    out="$(cat "$FAKE/out")"
}
fail() {
    echo "FAIL $current: $1"
    failures=$((failures + 1))
}
equals() { [ "$1" = "$2" ] || fail "$3: expected '$2', got '$1'"; }
contains() { [[ "$out" == *"$1"* ]] || fail "missing '$1' in: $out"; }
contains_log() { grep -qF "$1" "$repo/build/full_run.log" || fail "not in the log: $1"; }
count() { grep -c -- "$1" "$FAKE/calls"; }
# The scales were set back on each emulator of the run, while its slot was still held.
restored() { equals "$(sort "$FAKE/restored" 2>/dev/null | tr '\n' ' ')" "$1" "scales set back (serial, locks held)"; }
both="emulator-5554 2 emulator-5556 2 "
released() {
    equals "$(ls -A "$FAKE/locks")" "$1" "locks left"
    [ ! -d "$repo/build/full_run.lock" ] || fail "worktree lock left"
}
red() {  # $1 = testcases, $2 = failures: the run is reported as failed
    equals "$status" 1 status
    contains "full run 1 rc=1 testcases=$1 failures=$2 "
    released ""
}

setup clean
run
equals "$status" 0 status
contains "full run 1 rc=0 testcases=3 failures=0 time="
contains "emulators=2"
released ""
equals "$(count '^-s emulator-5554 .*-e listener dev.Clear -e numShards 2 -e shardIndex 0 dev.stackfall.test/')" 1 "first half"
equals "$(count '^-s emulator-5556 .*-e listener dev.Clear -e numShards 2 -e shardIndex 1 dev.stackfall.test/')" 1 "second half"
equals "$(count ' shell am instrument -w -r --no-window-animation -e listener .*shardIndex')" 2 "halves without window animations"
equals "$(count no-window-animation)" 2 "no window animations for the halves only"
restored "$both"
equals "$(count ' install -r -t ')" 4 installs
equals "$(count ' uninstall dev.stackfall$')" 4 "uninstalls before and after"
equals "$(grep -vc '^-s emulator-555[46] ' "$FAKE/calls")" 0 "unpinned adb calls"
equals "$(count UNEXPECTED)" 0 "unknown adb calls"
equals "$(wc -l < "$FAKE/gradle" | tr -d ' ')" 1 "Gradle runs"
# The long limit is for running tests only: a wedged emulator must not hold a slot for long.
equals "$(grep -c '^60 -s emulator-555[46] uninstall ' "$FAKE/limits")" 8 "short limits"
equals "$(grep -c '^60 -s emulator-555[46] shell pm ' "$FAKE/limits")" 2 "short limits of pm"
equals "$(grep -c '^300 .* install -r -t ' "$FAKE/limits")" 4 "install limits"
equals "$(grep -c '^300 .* -e log true ' "$FAKE/limits")" 1 "list limit"
equals "$(grep -c '^2400 .* shell am instrument .*shardIndex' "$FAKE/limits")" 2 "run limits"

setup three_runs
RUNS=3 run
equals "$status" 0 status
contains "full run 3 rc=0 testcases=3"
equals "$(count 'shardIndex 1')" 3 "second halves"
equals "$(wc -l < "$FAKE/gradle" | tr -d ' ')" 1 "Gradle runs"

setup no_runs
RUNS=0 run
equals "$status" 1 status
contains "RUNS must be a number"
contains_log "RUNS must be a number"

setup one_slot
mkdir "$FAKE/locks/.emulator-lock"
echo "other now" > "$FAKE/locks/.emulator-lock/owner"
{ result a 0; result b 0; result c 0; ok_end 3; } > "$FAKE/half0"
run
equals "$status" 0 status
contains "only one slot is free: running everything on emulator-5556"
restored "emulator-5556 2 "
contains "emulators=1"
equals "$(count numShards)" 0 "shard arguments"
released .emulator-lock

# The second run of the halves is not clean here: the first run must still decide the status.
setup failing_test
{ result a -2 'java.lang.AssertionError: expected 1\r\nbut was 2\r\n\tat dev.T.a(T.kt:1)'; result b 0; bad_end; } > "$FAKE/half0"
run
red 3 1
contains "FAILED dev.T#a: java.lang.AssertionError: expected 1 but was 2"
restored "$both"
[[ "$out" != *"T.kt:1"* ]] || fail "stack trace in the message"

# The result of the test counts, whatever the last line says.
setup failure_before_ok
{ result a -2 boom; result b 0; ok_end 2; } > "$FAKE/half0"
run
red 3 1

setup error_in_test
{ result a 0; result b -1 boom; bad_end; } > "$FAKE/half0"
run
red 3 1
contains "FAILED dev.T#b: boom"

setup crash
{ result c 1 | head -n 3; printf 'INSTRUMENTATION_RESULT: shortMsg=Process crashed.\r\nINSTRUMENTATION_CODE: 0\r\n'; } > "$FAKE/half1"
run
red 2 1
contains "did not end with OK INSTRUMENTATION_RESULT: shortMsg=Process crashed."
contains "FAILED dev.T#c: started and never ended"
contains "no result: dev.T#c"

setup no_result_line
result c 0 > "$FAKE/half1"
run
red 3 0

setup ok_without_code
{ result c 0; ok_end 1 | grep -v INSTRUMENTATION_CODE; } > "$FAKE/half1"
run
red 3 0

setup adb_status
touch "$FAKE/adb_fails1"
run
red 3 0

setup test_missing
ok_end 0 > "$FAKE/half1"
run
red 2 0
contains "the APK has 3 tests, 2 results"

setup test_twice
{ result c 0; result a 0; ok_end 2; } > "$FAKE/half1"
run
red 4 0
contains "ran twice: dev.T#a"

setup one_twice_one_missing
{ result a 0; ok_end 1; } > "$FAKE/half1"
run
red 3 0
contains "ran twice: dev.T#a"
contains "no result: dev.T#c"

setup empty_apk
ok_end 0 > "$FAKE/list"
ok_end 0 > "$FAKE/half0"
ok_end 0 > "$FAKE/half1"
run
red 0 0

setup list_cut_off
{ result a 0; result b 0; result c 0; } > "$FAKE/list"
run
red 3 0
contains "could not list the tests"

setup one_bad_run_of_two
touch "$FAKE/adb_fails0"
RUNS=2 run
equals "$status" 1 status
contains "full run 1 rc=1"
contains "full run 2 rc=0"

for broken in no_install stuck_package; do
    setup "$broken"
    touch "$FAKE/$broken"
    run
    red 0 0
    contains "install failed"
    equals "$(count 'am instrument')" 0 "test starts"
done

setup build_fails
touch "$FAKE/build_fails"
run
equals "$status" 1 status
equals "$(count .)" 0 "adb calls"
released ""

setup unreadable_argument
echo '        testInstrumentationRunnerArguments += mapOf("a" to "b")' >> "$repo/app/build.gradle.kts"
run
equals "$status" 1 status
equals "$(count .)" 0 "adb calls"

setup already_running
mkdir -p "$repo/build/full_run.lock"
run
equals "$status" 1 status
[ -d "$repo/build/full_run.lock" ] || fail "removed the other run's lock"
equals "$(count .)" 0 "adb calls"

setup phone_serial
sed -i 's/^    serial="emulator-\$(_emu_port "\$slot")"/    serial=R3CX10LJ0WW/' "$repo/tools/emulator_slot.sh"
run
equals "$status" 1 status
contains "refusing serial 'R3CX10LJ0WW'"
equals "$(count .)" 0 "adb calls"
released ""

# Ctrl+C (INT to the process group) and TERM, while both halves run.
for signal in INT TERM; do
    setup "stopped_by_$signal"
    touch "$FAKE/hang"
    set -m
    AS=exec environment bash "$repo/tools/full_run.sh" > "$FAKE/out" 2>&1 &
    pid=$!
    set +m
    for _ in {1..100}; do [ "$(count shardIndex)" = 2 ] && break; sleep 0.2; done
    start=$SECONDS
    kill "-$signal" -- "-$pid"
    wait "$pid"
    status=$?
    [ "$status" != 0 ] || fail "status 0"
    [ $((SECONDS - start)) -lt 30 ] || fail "the halves went on"
    equals "$(count 'force-stop dev.stackfall')" 2 "force-stops"
    restored "$both"
    [ "$(grep -n 'force-stop' "$FAKE/calls" | tail -n 1 | cut -d: -f1)" -lt "$(grep -n 'settings put' "$FAKE/calls" | head -n 1 | cut -d: -f1)" ] \
        || fail "scales set back before the halves were stopped"
    released ""
done

setup killed_alone
touch "$FAKE/hang"
AS=exec environment bash "$repo/tools/full_run.sh" > "$FAKE/out" 2>&1 &
pid=$!
for _ in {1..100}; do [ "$(cat "$FAKE/hung" 2>/dev/null | wc -l)" -ge 2 ] && break; sleep 0.2; done
kill -TERM "$pid"
wait "$pid"
sleep 2
while read -r half; do
    ! kill -0 "$half" 2>/dev/null || { fail "half $half still runs"; kill "$half"; }
done < "$FAKE/hung"
released ""

setup hung_half
touch "$FAKE/hang"
start=$SECONDS
FULLRUN_TIMEOUT=3 run
[ $((SECONDS - start)) -lt 40 ] || fail "the time limit did not stop the halves"
red 0 0
contains "adb failed or timed out"
restored "$both"

# Skipped tests are named, and the run is not clean.
setup ignored_test
{ result a 0; result b -3; ok_end 2; } > "$FAKE/half0"
run
red 3 0
contains "SKIPPED dev.T#b"

setup assumption_failed
{ result a -4 'org.junit.AssumptionViolatedException: not here'; result b 0; ok_end 2; } > "$FAKE/half0"
run
red 3 0
contains "SKIPPED dev.T#a: org.junit.AssumptionViolatedException: not here"

# The real slot script behind one that notes who asks and how long it may wait, and never waits.
noting_slots() {
    mv "$repo/tools/emulator_slot.sh" "$repo/tools/real_slot.sh"
    printf '%s\n' 'echo "$1 $2 ${EMU_GIVE_UP_SECONDS-unset}" >> "$FAKE/slot_calls"' \
        'EMU_GIVE_UP_SECONDS=0 exec bash tools/real_slot.sh "$@"' > "$repo/tools/emulator_slot.sh"
}
owners() { sed -n 's/^acquire \([^ ]*\) .*/\1/p' "$FAKE/slot_calls"; }
hold() {  # $1 = slot lock suffix ("" or "-2"), $2 = owner
    mkdir "$FAKE/locks/.emulator-lock$1"
    echo "$2 now" > "$FAKE/locks/.emulator-lock$1/owner"
}

setup default_wait_and_owner
noting_slots
git -C "$repo" init -q
WAIT= NAME= run
equals "$status" 0 status
contains " with uncommitted changes, building"
equals "$(sed -n 's/^acquire .* //p' "$FAKE/slot_calls" | tr '\n' ' ')" "unset 120 " "waits for the two slots"
first="$(owners)"
[[ "$first" =~ ^fullrun-[0-9]+-a ]] || fail "owner without a process id: $first"
: > "$FAKE/slot_calls"
WAIT= NAME= run
[ "$(owners)" != "$first" ] || fail "two runs with the same owners: $first"
: > "$FAKE/slot_calls"
WAIT= run
[[ "$(owners)" =~ ^t-[0-9]+-a ]] || fail "a given name without a process id: $(owners)"

for holder in t t-a t-4711-b; do
    setup "owner_in_use_$holder"
    hold "" "$holder"
    run
    equals "$status" 1 status
    contains "OWNER=t already holds a slot"
    released .emulator-lock
    [ ! -f "$FAKE/gradle" ] || fail "built although refused"
    equals "$(count .)" 0 "adb calls"
done

# Another name that only starts the same is no reason to refuse.
setup owner_alike
hold "" t2-a
{ result a 0; result b 0; result c 0; ok_end 3; } > "$FAKE/half0"
run
equals "$status" 0 status
released .emulator-lock

if [ "$failures" -ne 0 ]; then
    echo "$failures failure(s)"
    exit 1
fi
echo "full_run tests passed"
