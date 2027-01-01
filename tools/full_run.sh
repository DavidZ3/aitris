#!/usr/bin/env bash
# The full connected run, split over both emulator slots (#248, AGENTS.md section 4).
#   bash tools/full_run.sh            RUNS=3 for several runs; OWNER=<name> names the slot owners
# Log: build/full_run.log, raw output: build/full_run/. Status 0 only when every run is clean,
# which a skipped test is not.
# Gradle only builds the two APKs. Each half is an `am instrument` of one shard of them, because two
# Gradle runs in one build directory get in each other's way.
# The halves run with --no-window-animation, which sets the three animation scales of the emulator to
# 0: activities open and close at once. Compose under a test rule does not read them (#248).
set -u
cd "$(dirname "$0")/.." || exit 1
out=build/full_run
log=build/full_run.log
sdk="${LOCALAPPDATA:+$LOCALAPPDATA/Android/Sdk}"
sdk="${ANDROID_SDK_ROOT:-${sdk:-$HOME/AppData/Local/Android/Sdk}}"
owner="${OWNER:-fullrun}-$$"  # unique for each run: two runs never share a slot or a lock
runner=dev.stackfall.test/androidx.test.runner.AndroidJUnitRunner
serials=()
pids=()
EXEC=""  # "exec" for a call that is to be stopped by its process id
LIMIT=""  # seconds for one adb call, 60 unless set for the call

say() { echo "$*" | tee -a "$log"; }
die() { say "$*"; exit 1; }
adbs() {  # $1 = serial, rest = adb arguments. Never anything but an emulator: the owner's phone.
    [[ "$1" =~ ^emulator-[0-9]{4}$ ]] || { say "refusing serial '$1': not emulator-NNNN"; return 1; }
    local serial="$1"
    shift
    $EXEC timeout "${LIMIT:-60}" "$sdk/platform-tools/adb" -s "$serial" "$@"
}
cleanup() {
    trap '' INT TERM
    # A run that was cut off goes on inside the emulator until its processes are stopped.
    if [ ${#pids[@]} -gt 0 ]; then
        kill "${pids[@]}" 2>/dev/null
        for serial in "${serials[@]}"; do adbs "$serial" shell am force-stop dev.stackfall; done
    fi
    # "am instrument" sets the animation scales back only if it lives to the end of the run: a killed
    # adb kills it, and the emulator stays without animations for whoever takes it next.
    for serial in "${serials[@]}"; do
        adbs "$serial" shell 'for s in window_animation transition_animation animator_duration; do settings put global ${s}_scale 1; done'
    done
    # By owner, not by what acquire printed: Ctrl+C can hit between the lock and that line.
    for name in "$owner-a" "$owner-b"; do
        for slot in {1..9}; do bash tools/emulator_slot.sh release "$slot" "$name" 2>/dev/null; done
    done
    rmdir build/full_run.lock
}
acquire() {  # $1 = owner
    local line
    line="$(bash tools/emulator_slot.sh acquire "$1" | tail -n 1; exit "${PIPESTATUS[0]}")" || return 1
    serials+=("${line##*SERIAL=}")
    [[ "${serials[-1]}" =~ ^emulator-[0-9]{4}$ ]] || die "refusing serial '${serials[-1]}': not emulator-NNNN"
}
# A fresh install with no app data, which is what a Gradle connected run starts from.
prepare() {  # $1 = serial
    local apk
    adbs "$1" uninstall dev.stackfall.test > /dev/null 2>&1
    adbs "$1" uninstall dev.stackfall > /dev/null 2>&1
    [[ "$(adbs "$1" shell pm list packages dev.stackfall)" != *package:* ]] || return 1
    for apk in app-debug app-debug-androidTest; do
        LIMIT=300 adbs "$1" install -r -t "$out/$apk.apk" 2>&1 | grep -q Success || return 1
    done
}
# Prints "<status code> TAB <class#test> TAB <message>" for each result of `am instrument -r`.
# A test that started and never ended gets the code "crash".
parse() {
    awk '{ sub(/\r$/, ""); gsub(/\t/, " ") }
        /^INSTRUMENTATION_STATUS: / { s = substr($0, 25); eq = index(s, "="); key = substr(s, 1, eq - 1)
            v[key] = substr(s, eq + 1); more = (key == "stack") ? 4 : 0; next }
        /^INSTRUMENTATION_STATUS_CODE: / { id = v["class"] "#" v["test"]
            if ($2 == 1) open[id] = 1
            else if ($2 <= 0 && v["test"] != "") { delete open[id]; print $2 "\t" id "\t" v["stack"] }
            split("", v); more = 0; next }
        /^INSTRUMENTATION_|^\tat |^ at / { more = 0 }
        more > 0 { v["stack"] = v["stack"] " " $0; more-- }
        END { for (id in open) print "crash\t" id "\tstarted and never ended" }' "$1"
}
ended_ok() { grep -q '^INSTRUMENTATION_CODE: -1' "$1" && grep -qE '^OK \([0-9]+ tests?\)' "$1"; }

one_run() {  # $1 = run number
    local i="$1" k shard file bad=0 start=$SECONDS failed=0 ran=0 res="$out/run$1"
    : > "$res.results"
    for k in "${!serials[@]}"; do
        prepare "${serials[k]}" || { say "run $i: install failed on ${serials[k]}"; bad=1; }
    done
    if [ "$bad" = 0 ]; then
        # "log true" lists every test of the APK without running it: the number to reach.
        LIMIT=300 adbs "${serials[0]}" shell am instrument -w -r -e log true "$runner" > "$res-list.txt" 2>&1
        ended_ok "$res-list.txt" || { say "run $i: could not list the tests"; bad=1; }
        parse "$res-list.txt" | cut -f2 | sort > "$res-list.ids"
        for k in "${!serials[@]}"; do
            shard=""
            [ ${#serials[@]} = 1 ] || shard="-e numShards ${#serials[@]} -e shardIndex $k"
            # shellcheck disable=SC2086  # both are lists of words
            EXEC=exec LIMIT="${FULLRUN_TIMEOUT:-2400}" adbs "${serials[k]}" shell am instrument -w -r --no-window-animation $args $shard "$runner" \
                > "$res-$k.txt" 2>&1 &
            pids+=($!)
        done
        for k in "${!serials[@]}"; do
            file="$res-$k.txt"
            wait "${pids[k]}" || { say "run $i, ${serials[k]}: adb failed or timed out"; bad=1; }
            ended_ok "$file" || { bad=1
                say "run $i, ${serials[k]}: did not end with OK $(grep -m1 'shortMsg=' "$file" | tr -d '\r')"; }
            parse "$file" >> "$res.results"
        done
        pids=()
        grep -v '^crash' "$res.results" | cut -f2 | sort > "$res-ran.ids"
        ran=$(wc -l < "$res-ran.ids" | tr -d ' ')
        if [ ! -s "$res-list.ids" ] || ! cmp -s "$res-list.ids" "$res-ran.ids"; then
            say "run $i: the APK has $(wc -l < "$res-list.ids" | tr -d ' ') tests, $ran results"
            comm -23 "$res-list.ids" "$res-ran.ids" | sed 's/^/no result: /' | head -n 20 | tee -a "$log"
            uniq -d "$res-ran.ids" | sed 's/^/ran twice: /' | head -n 20 | tee -a "$log"
            bad=1
        fi
        awk -F'\t' '$1 == "-1" || $1 == "-2" || $1 == "crash" { print "FAILED " $2 ": " $3 }' \
            "$res.results" > "$res.failed"
        failed=$(wc -l < "$res.failed" | tr -d ' ')
        [ "$failed" = 0 ] || { tee -a "$log" < "$res.failed"; bad=1; }
        # A skipped test checked nothing, so the run is not clean.
        awk -F'\t' '$1 == "-3" || $1 == "-4" { print "SKIPPED " $2 ": " $3 }' "$res.results" > "$res.skipped"
        [ ! -s "$res.skipped" ] || { tee -a "$log" < "$res.skipped"; bad=1; }
    fi
    for k in "${!serials[@]}"; do  # as Gradle does after a run
        adbs "${serials[k]}" uninstall dev.stackfall.test > /dev/null 2>&1
        adbs "${serials[k]}" uninstall dev.stackfall > /dev/null 2>&1
    done
    say "full run $i rc=$bad testcases=$ran failures=$failed time=$((SECONDS - start))s emulators=${#serials[@]}"
    return "$bad"
}

mkdir -p build
mkdir build/full_run.lock 2>/dev/null \
    || { echo "a full run is active in this worktree; if not, remove build/full_run.lock"; exit 1; }
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
rm -rf "$out"
mkdir -p "$out"
: > "$log"
[[ "${RUNS:-1}" =~ ^[1-9][0-9]*$ ]] || die "RUNS must be a number from 1"
# A name that holds a slot is in use: refuse it before the build, and do not share.
if [ -n "${OWNER:-}" ]; then
    for file in "${EMU_LOCK_BASE:-/c/dev}"/.emulator-lock*/owner; do
        [ -f "$file" ] && read -r holder _ < "$file" && [[ "$holder" =~ ^"$OWNER"(-[0-9]+)?(-[ab])?$ ]] \
            && die "OWNER=$OWNER already holds a slot (${file%/owner}): release it, or leave OWNER unset"
    done
fi

# The arguments Gradle would pass to the runner.
args="$(sed -n 's/^ *testInstrumentationRunnerArguments\["\([^"]*\)"\] = "\([^" ]*\)"\r*$/-e \1 \2/p' app/build.gradle.kts | tr '\n' ' ')"
[ "$(grep -c 'testInstrumentationRunnerArguments' app/build.gradle.kts)" = "$(grep -o -- '-e ' <<< "$args" | wc -l | tr -d ' ')" ] \
    || die "cannot read every testInstrumentationRunnerArguments line of app/build.gradle.kts"

studio="/c/Program Files/Android/Android Studio/jbr"
[ ! -d "$studio" ] || export JAVA_HOME="$studio"
dirty=""
[ -z "$(git status --porcelain 2>/dev/null)" ] || dirty=" with uncommitted changes"
say "head $(git rev-parse --short HEAD 2>/dev/null)$dirty, building"
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --max-workers=2 --console=plain \
    > "$out/build.log" 2>&1 || die "build failed, see $out/build.log"
cp app/build/outputs/apk/debug/app-debug.apk \
    app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk "$out" || die "APK missing"

acquire "$owner-a" || die "no emulator slot"
EMU_GIVE_UP_SECONDS="${SECOND_SLOT_WAIT:-120}" acquire "$owner-b" \
    || say "only one slot is free: running everything on ${serials[0]}"

status=0
for ((run = 1; run <= ${RUNS:-1}; run++)); do
    one_run "$run" || status=1
done
exit "$status"
