#!/usr/bin/env bash
# Tests for tools/emulator_slot.sh. A fake adb and a fake emulator in a temporary SDK stand in
# for the real ones, and the lock dirs live in a temporary EMU_LOCK_BASE: no device is touched.
# Usage: bash tools/test_emulator_slot.sh
set -u

script="$(cd "$(dirname "$0")" && pwd)/emulator_slot.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
failures=0
current=""

mkdir -p "$tmp/sdk/platform-tools" "$tmp/sdk/emulator"

# State lives in files under $FAKE: "anr" (process of the focused ANR dialog), "need" (how many
# dismissals it takes to close it).
cat > "$tmp/sdk/platform-tools/adb" <<'FAKE_ADB'
#!/usr/bin/env bash
echo "$*" >> "$FAKE/calls"
[ "${1:-}" = -s ] || { echo "UNPINNED $*" >> "$FAKE/calls"; exit 1; }
shift 2
dismiss() {
    local need=1
    [ -f "$FAKE/need" ] && need="$(cat "$FAKE/need")"
    if [ "$need" -le 1 ]; then rm -f "$FAKE/anr"; else echo $((need - 1)) > "$FAKE/need"; fi
}
case "$*" in
    devices)
        echo "List of devices attached"
        [ -f "$FAKE/not_listed" ] || printf 'emulator-5554\tdevice\nemulator-5556\tdevice\n' ;;
    "shell getprop sys.boot_completed")
        [ -f "$FAKE/adb_slow" ] && sleep 4
        printf '1\r\n' ;;
    "shell pm path android")
        [ -f "$FAKE/pm_broken" ] && { echo "cmd: Can't find service: package"; exit 20; }
        printf 'package:/system/framework/framework-res.apk\r\n' ;;
    "shell settings put global hide_error_dialogs 1") [ ! -f "$FAKE/settings_broken" ] ;;
    "shell dumpsys window")
        [ -f "$FAKE/dumpsys_hangs" ] && exec sleep 120
        [ -f "$FAKE/dumpsys_broken" ] && { echo "Can't find service: window"; exit 0; }
        if [ -f "$FAKE/anr" ]; then
            printf '  mCurrentFocus=Window{1a2b u0 Application Not Responding: %s}\r\n' "$(cat "$FAKE/anr")"
        else
            # An ANR window that exists but does not have focus must be ignored.
            printf '  Window{9f u0 Application Not Responding: com.example.unfocused}:\r\n'
            printf '  mCurrentFocus=Window{3c4d u0 dev.stackfall/dev.stackfall.MainActivity}\r\n'
        fi ;;
    "shell am force-stop "*) # "orphan": the process is already gone, force-stop changes nothing.
        [ ! -f "$FAKE/orphan" ] && [ "$4" = "$(cut -d: -f1 "$FAKE/anr")" ] && dismiss ;;
    "shell rm -f /sdcard/emu_slot_ui.xml; uiautomator dump "*)
        printf '<node resource-id="android:id/aerr_close" bounds="[10,20][30,40]" />'
        printf '<node resource-id="android:id/aerr_wait" class="x" bounds="[100,200][300,500]" />\n' ;;
    "shell input tap 200 350") dismiss ;;
    "shell input tap "*) ;;
    *) echo "UNEXPECTED $*" >> "$FAKE/calls"; exit 1 ;;
esac
FAKE_ADB
cat > "$tmp/sdk/emulator/emulator" <<'FAKE_EMULATOR'
#!/usr/bin/env bash
echo "$*" >> "$FAKE/emulator_started"
FAKE_EMULATOR
chmod +x "$tmp/sdk/platform-tools/adb" "$tmp/sdk/emulator/emulator"

setup() {  # $1 = test name
    current="$1"
    export FAKE="$tmp/$1"
    mkdir -p "$FAKE/locks" "$FAKE/avd"
    : > "$FAKE/calls"
}

# Runs the script against the fakes; sets $status, $out (stdout) and $err (stderr).
run() {
    env ANDROID_SDK_ROOT="$tmp/sdk" LOCALAPPDATA="$tmp" ANDROID_AVD_HOME="$FAKE/avd" \
        EMU_LOCK_BASE="$FAKE/locks" EMU_ANR_WAIT_SECONDS=0 \
        EMU_GIVE_UP_SECONDS="${EMU_GIVE_UP_SECONDS:-0}" EMU_BOOT_TIMEOUT_SECONDS="${EMU_BOOT_TIMEOUT_SECONDS:-30}" \
        bash "$script" "$@" > "$FAKE/out" 2> "$FAKE/err"
    status=$?
    out="$(cat "$FAKE/out")"
    err="$(cat "$FAKE/err")"
}

fail() {
    echo "FAIL $current: $1"
    failures=$((failures + 1))
}
equals() { [ "$1" = "$2" ] || fail "$3: expected '$2', got '$1'"; }
contains() { [[ "$1" == *"$2"* ]] || fail "missing '$2' in: $1"; }
lacks() { [[ "$1" != *"$2"* ]] || fail "unexpected '$2' in: $1"; }
count() { grep -c -- "$1" "$FAKE/calls"; }
last_line() { printf '%s\n' "$out" | tail -n 1; }
# Every adb call carries -s <serial>, and only the fake's known commands were used.
pinned_to() {
    equals "$(grep -vc "^-s $1 " "$FAKE/calls")" 0 "adb calls not pinned to $1"
    equals "$(count UNEXPECTED)" 0 "unknown adb commands"
}
hold() {  # $1 = slot lock suffix ("" or "-2"), $2 = owner
    mkdir "$FAKE/locks/.emulator-lock$1"
    echo "$2 now" > "$FAKE/locks/.emulator-lock$1/owner"
}

setup healthy
run acquire me
equals "$status" 0 status
equals "$(last_line)" "SLOT=1 SERIAL=emulator-5554" "last line"
equals "$(count 'shell settings put global hide_error_dialogs 1')" 1 "settings calls"
equals "$(count 'shell dumpsys window')" 1 "focus checks"
equals "$(count force-stop)" 0 "force-stops"
equals "$(count 'input tap')" 0 taps
lacks "$err" WARNING
[ ! -f "$FAKE/emulator_started" ] || fail "started an emulator although adb lists the serial"
pinned_to emulator-5554

setup not_listed
touch "$FAKE/not_listed"
run acquire me
equals "$status" 0 status
for _ in {1..30}; do [ -f "$FAKE/emulator_started" ] && break; sleep 1; done
contains "$(cat "$FAKE/emulator_started" 2>/dev/null)" "-port 5554"
pinned_to emulator-5554

setup named_package
echo com.google.android.apps.wellbeing > "$FAKE/anr"
run acquire me
equals "$status" 0 status
equals "$(last_line)" "SLOT=1 SERIAL=emulator-5554" "last line"
equals "$(count 'shell am force-stop com.google.android.apps.wellbeing')" 1 "force-stops"
equals "$(count 'shell dumpsys window')" 2 "focus checks"
equals "$(count 'input tap')" 0 taps
lacks "$err" WARNING
[ ! -f "$FAKE/anr" ] || fail "dialog still up"
pinned_to emulator-5554

setup process_suffix
echo com.example.app:remote > "$FAKE/anr"
run acquire me
equals "$(grep -c 'shell am force-stop com.example.app$' "$FAKE/calls")" 1 "force-stops"
lacks "$err" WARNING

setup system_dialog
echo system > "$FAKE/anr"
run acquire me
equals "$status" 0 status
equals "$(count 'shell input tap 200 350')" 1 "taps on Wait"
equals "$(count 'input tap')" 1 "all taps"
equals "$(count force-stop)" 0 "force-stops"
lacks "$err" WARNING
pinned_to emulator-5554

setup third_try_works
echo com.example.app > "$FAKE/anr"
echo 3 > "$FAKE/need"
run acquire me
equals "$(count force-stop)" 1 "force-stops"
equals "$(count 'input tap')" 2 "taps on Wait"
lacks "$err" WARNING

setup orphaned_dialog
echo com.example.app > "$FAKE/anr"
touch "$FAKE/orphan"
run acquire me
equals "$(count force-stop)" 1 "force-stops"
equals "$(count 'shell input tap 200 350')" 1 "taps on Wait"
equals "$(count 'shell dumpsys window')" 3 "focus checks"
lacks "$err" WARNING

setup dialog_stays
echo com.example.app > "$FAKE/anr"
echo 99 > "$FAKE/need"
run acquire me
equals "$status" 0 status
equals "$(last_line)" "SLOT=1 SERIAL=emulator-5554" "last line"
equals "$(count force-stop)" 1 "force-stops"
equals "$(count 'input tap')" 2 "taps on Wait"
equals "$(count 'shell dumpsys window')" 4 "focus checks"
contains "$err" "WARNING: ANR dialog of 'com.example.app' is still on screen on emulator-5554"

setup hostile_name
echo 'x.y;reboot' > "$FAKE/anr"
run acquire me
equals "$status" 0 status
equals "$(count reboot)" 0 "device commands with the name"
equals "$(count force-stop)" 0 "force-stops"
equals "$(count 'shell input tap 200 350')" 1 "taps on Wait"
lacks "$err" WARNING

setup focus_unreadable
touch "$FAKE/dumpsys_broken"
run acquire me
equals "$status" 0 status
contains "$err" "WARNING: cannot read the window focus of emulator-5554"

setup adb_hangs
touch "$FAKE/dumpsys_hangs"
start=$SECONDS
EMU_ADB_TIMEOUT_SECONDS=1 run acquire me
equals "$status" 0 status
[ $((SECONDS - start)) -lt 90 ] || fail "a hung adb call was not cut off"
contains "$err" "cannot read the window focus"

setup settings_fail
touch "$FAKE/settings_broken"
run acquire me
equals "$status" 0 status
contains "$err" "WARNING: could not set hide_error_dialogs on emulator-5554"

setup second_slot_and_foreign_serial
hold "" someone
echo com.example.app > "$FAKE/anr"
ANDROID_SERIAL=PHONE123 run acquire me
equals "$(last_line)" "SLOT=2 SERIAL=emulator-5556" "last line"
pinned_to emulator-5556

setup acquire_twice
run acquire me
run acquire me
equals "$status" 0 status
equals "$(last_line)" "SLOT=1 SERIAL=emulator-5554" "last line"
[ ! -d "$FAKE/locks/.emulator-lock-2" ] || fail "took a second slot"

setup never_boots
touch "$FAKE/pm_broken"
EMU_BOOT_TIMEOUT_SECONDS=1 run acquire me
equals "$status" 4 status
equals "$out" "" stdout
contains "$err" "emulator-5554 did not finish booting within 1s"
contains "$err" "system_server may be crash-looping. Nothing was killed"
contains "$err" "only while you hold this slot"
contains "$err" "EMU_SKIP_BOOT=1 bash tools/emulator_slot.sh acquire me"
contains "$err" "only if it prints SERIAL=emulator-5554"
contains "$err" "\"$tmp/sdk/platform-tools/adb\" -s emulator-5554 emu kill"
equals "$(count 'emu kill')" 0 "emu kill calls"
equals "$(count hide_error_dialogs)" 0 "ANR clearing before boot"
[ ! -d "$FAKE/locks/.emulator-lock" ] || fail "lock kept"
[ ! -f "$FAKE/emulator_started" ] || fail "started an emulator although adb lists the serial"
pinned_to emulator-5554

# The boot timeout is wall-clock time, so slow adb calls count: at 4 s a call, a 6 s limit
# leaves room for two checks. Counting only the 2 s pauses would make three.
setup never_boots_slow_adb
touch "$FAKE/pm_broken" "$FAKE/adb_slow"
EMU_BOOT_TIMEOUT_SECONDS=6 run acquire me
equals "$status" 4 status
[ "$(count 'getprop sys.boot_completed')" -le 2 ] || fail "the timeout ignored the time adb took"

setup default_is_two_slots
hold "" a
hold -2 b
EMU_SKIP_BOOT=1 EMU_GIVE_UP_SECONDS=0 run acquire me
equals "$status" 3 status
[ ! -d "$FAKE/locks/.emulator-lock-3" ] || fail "took slot 3"
EMU_SLOTS=3 EMU_SKIP_BOOT=1 EMU_GIVE_UP_SECONDS=0 run acquire me
equals "$status" 0 status
equals "$(last_line)" "SLOT=3 SERIAL=emulator-5558" "last line"
equals "$(wc -l < "$FAKE/calls" | tr -d ' ')" 0 "adb calls with EMU_SKIP_BOOT"

# The script only ever builds emulator serials, so the guard is tested on the function itself.
setup serial_guard
eval "$(sed -n '/^_emu_adb() {/,/^}/p' "$script")"
for bad in PHONE123 "" emulator- emulator-55540 emulator-5554x "x emulator-5554"; do
    _emu_adb "$tmp/sdk/platform-tools/adb" "$bad" devices > /dev/null 2>&1 && fail "accepted '$bad'"
done
equals "$(wc -l < "$FAKE/calls" | tr -d ' ')" 0 "adb calls for refused serials"
_emu_adb "$tmp/sdk/platform-tools/adb" emulator-5554 devices > /dev/null || fail "refused emulator-5554"
unset -f _emu_adb

setup sourced
left="$(env ANDROID_SDK_ROOT="$tmp/sdk" LOCALAPPDATA="$tmp" EMU_LOCK_BASE="$FAKE/locks" \
    EMU_GIVE_UP_SECONDS=0 EMU_BOOT_TIMEOUT_SECONDS=30 \
    bash -c 'source "$1" acquire me > /dev/null 2>&1; echo "$? $ANDROID_SERIAL $(compgen -A function _emu | wc -l)"' test "$script")"
equals "$(echo $left)" "0 emulator-5554 0" "status, serial and leftover functions"

if [ "$failures" -ne 0 ]; then
    echo "$failures failure(s)"
    exit 1
fi
echo "emulator_slot tests passed"
