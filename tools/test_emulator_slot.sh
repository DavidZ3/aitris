#!/usr/bin/env bash
# Tests for tools/emulator_slot.sh. A fake adb and a fake emulator in a temporary SDK stand in
# for the real ones, and the lock dirs live in a temporary EMU_LOCK_BASE: no device is touched.
# Usage: bash tools/test_emulator_slot.sh
set -u
# The caller's settings (EMU_SLOTS, EMU_SKIP_BOOT, ...) must not reach the script under test.
unset "${!EMU_@}"

script="$(cd "$(dirname "$0")" && pwd)/emulator_slot.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
failures=0
current=""

mkdir -p "$tmp/sdk/platform-tools" "$tmp/sdk/emulator"

# State lives in files under $FAKE: "anr" (process of the focused ANR dialog), "need" (how many
# dismissals it takes to close it), "cutout" (top inset of the display cutout, 132 if absent),
# "repairable" (turning the overlay off and on brings the cutout back).
cat > "$tmp/sdk/platform-tools/adb" <<'FAKE_ADB'
#!/usr/bin/env bash
echo "$*" >> "$FAKE/calls"
[ "${1:-}" = -s ] || { echo "UNPINNED $*" >> "$FAKE/calls"; exit 1; }
shift 2
# "hang" holds the one adb command that never answers.
[ -f "$FAKE/hang" ] && [ "$*" = "$(cat "$FAKE/hang")" ] && exec sleep 120
waited() {  # $1 = file holding the time of an earlier step
    [ $(($(date +%s) - $(cat "$1"))) -ge $((EMU_CUTOUT_WAIT_SECONDS - 1)) ]
}
dismiss() {
    local need=1
    [ -f "$FAKE/need" ] && need="$(cat "$FAKE/need")"
    if [ "$need" -le 1 ]; then rm -f "$FAKE/anr"; else echo $((need - 1)) > "$FAKE/need"; fi
}
case "$*" in
    devices)
        # "devices_failures": how many more calls end as a timeout does.
        if [ -f "$FAKE/devices_failures" ]; then
            left="$(cat "$FAKE/devices_failures")"
            [ "$left" -gt 0 ] && { echo $((left - 1)) > "$FAKE/devices_failures"; exit 124; }
        fi
        echo "List of devices attached"
        [ -f "$FAKE/not_listed" ] ||
            printf 'emulator-%s\tdevice\n' 5554 5556 5558 ;;
    "shell getprop sys.boot_completed")
        [ -f "$FAKE/adb_slow" ] && sleep 4
        if [ -f "$FAKE/not_booted" ]; then printf '\r\n'; else printf '1\r\n'; fi ;;
    "shell pm path android")
        [ -f "$FAKE/pm_broken" ] && { echo "cmd: Can't find service: package"; exit 20; }
        printf 'package:/system/framework/framework-res.apk\r\n' ;;
    "shell settings put global hide_error_dialogs 1") [ ! -f "$FAKE/settings_broken" ] ;;
    "shell rc=0; for s in window_animation transition_animation animator_duration; do settings put global \${s}_scale 1 || rc=1; done; exit \$rc")
        [ ! -f "$FAKE/scales_broken" ] ;;
    "shell dumpsys window")
        [ -f "$FAKE/dumpsys_broken" ] && { echo "Can't find service: window"; exit 0; }
        if [ -f "$FAKE/anr" ]; then
            printf '  mCurrentFocus=Window{1a2b u0 Application Not Responding: %s}\r\n' "$(cat "$FAKE/anr")"
        else
            # An ANR window that exists but does not have focus must be ignored.
            printf '  Window{9f u0 Application Not Responding: com.example.unfocused}:\r\n'
            printf '  mCurrentFocus=Window{3c4d u0 dev.stackfall/dev.aitris.MainActivity}\r\n'
        fi ;;
    "shell am force-stop "*) # "orphan": the process is already gone, force-stop changes nothing.
        [ ! -f "$FAKE/orphan" ] && [ "$4" = "$(cut -d: -f1 "$FAKE/anr")" ] && dismiss ;;
    "shell rm -f /sdcard/emu_slot_ui.xml; uiautomator dump "*)
        printf '<node resource-id="android:id/aerr_close" bounds="[10,20][30,40]" />'
        printf '<node resource-id="android:id/aerr_wait" class="x" bounds="[100,200][300,500]" />\n' ;;
    "shell input tap 200 350") dismiss ;;
    "shell input tap "*) ;;
    "shell dumpsys window displays")
        # A new inset shows only after the overlay had time to settle.
        top=132
        [ -f "$FAKE/cutout" ] && top="$(cat "$FAKE/cutout")"
        [ -f "$FAKE/enabled_at" ] && [ -f "$FAKE/repairable" ] && waited "$FAKE/enabled_at" && top=132
        [ -f "$FAKE/recheck_broken" ] && [ -f "$FAKE/enabled_at" ] && exit 124
        [ -f "$FAKE/displays_garbled" ] && { echo "Can't find service: window"; exit 0; }
        printf '  Display: mDisplayId=0\r\n'
        printf '      mDisplayCutout=DisplayCutout{insets=Rect(0, %s - 0, 0) waterfall=Insets{}}\r\n' "$top"
        # A timed out call may have printed a part of its output.
        [ ! -f "$FAKE/displays_broken" ] ;;
    "shell cmd overlay list")
        printf 'android\r\n[x] com.android.internal.emulation.pixel_8a\r\n'
        for part in internal systemui; do
            on=x
            [ -f "$FAKE/off_$part" ] && on=' '
            [ -f "$FAKE/no_overlay" ] || printf '[%s] com.android.%s.emulation.pixel_8\r\n' "$on" "$part"
        done
        [ ! -f "$FAKE/overlay_list_broken" ] ;;
    "shell cmd overlay disable --user 0 com.android."*.emulation.pixel_8)
        part="${7#com.android.}"
        touch "$FAKE/off_${part%%.*}"
        date +%s > "$FAKE/disabled_at"
        [ ! -f "$FAKE/disable_broken" ] ;;
    "shell cmd overlay enable --user 0 com.android."*.emulation.pixel_8)
        # "enable_failures": how many more calls end as a timeout does.
        if [ -f "$FAKE/enable_failures" ]; then
            left="$(cat "$FAKE/enable_failures")"
            [ "$left" -gt 0 ] && { echo $((left - 1)) > "$FAKE/enable_failures"; exit 124; }
        fi
        part="${7#com.android.}"
        rm -f "$FAKE/off_${part%%.*}"
        # Enabled again too soon, the overlay does not take effect.
        [ ! -f "$FAKE/disabled_at" ] || ! waited "$FAKE/disabled_at" || date +%s > "$FAKE/enabled_at" ;;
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
        EMU_LOCK_BASE="$FAKE/locks" EMU_ANR_WAIT_SECONDS=0 EMU_CUTOUT_WAIT_SECONDS="${EMU_CUTOUT_WAIT_SECONDS:-0}" \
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
equals "$(count 'shell dumpsys window$')" 1 "focus checks"
equals "$(count force-stop)" 0 "force-stops"
equals "$(count 'input tap')" 0 taps
lacks "$err" WARNING
[ ! -f "$FAKE/emulator_started" ] || fail "started an emulator although adb lists the serial"
pinned_to emulator-5554

setup animation_scales
run acquire me
equals "$(count 'shell rc=0; for s in window_animation transition_animation animator_duration; do settings put global')" 1 "animation resets"
touch "$FAKE/scales_broken"
run acquire me
equals "$status" 0 "status with a failed reset"
equals "$(last_line)" "SLOT=1 SERIAL=emulator-5554" "last line with a failed reset"
contains "$err" "WARNING: could not set the animation scales of emulator-5554 back to 1"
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
equals "$(count 'shell dumpsys window$')" 2 "focus checks"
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
equals "$(count 'shell dumpsys window$')" 3 "focus checks"
lacks "$err" WARNING

setup dialog_stays
echo com.example.app > "$FAKE/anr"
echo 99 > "$FAKE/need"
run acquire me
equals "$status" 0 status
equals "$(last_line)" "SLOT=1 SERIAL=emulator-5554" "last line"
equals "$(count force-stop)" 1 "force-stops"
equals "$(count 'input tap')" 2 "taps on Wait"
equals "$(count 'shell dumpsys window$')" 4 "focus checks"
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

# The limit applies to every call of the run, so it is loose enough for a loaded machine.
setup adb_hangs
echo "shell dumpsys window" > "$FAKE/hang"
start=$SECONDS
EMU_ADB_TIMEOUT_SECONDS=10 run acquire me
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
contains "$err" "never emu kill a slot you do not hold"
contains "$err" "EMU_SKIP_BOOT=1 bash tools/emulator_slot.sh acquire me"
contains "$err" 'Only if it prints "SLOT=1 SERIAL=emulator-5554"'
contains "$err" "\"$tmp/sdk/platform-tools/adb\" -s emulator-5554 emu kill"
contains "$err" "bash tools/emulator_slot.sh release 1 me"
contains "$err" "do not kill: release that one"
contains "$err" "bash tools/emulator_slot.sh release <slot it printed> me"
lacks "$err" "EMU_SLOTS="
equals "$(count 'emu kill')" 0 "emu kill calls"
equals "$(count hide_error_dialogs)" 0 "ANR clearing before boot"
[ ! -d "$FAKE/locks/.emulator-lock" ] || fail "lock kept"
[ ! -f "$FAKE/emulator_started" ] || fail "started an emulator although adb lists the serial"
pinned_to emulator-5554

setup boot_not_completed
touch "$FAKE/not_booted"
EMU_BOOT_TIMEOUT_SECONDS=1 run acquire me
equals "$status" 4 status
lacks "$out" "SLOT="
[ ! -d "$FAKE/locks/.emulator-lock" ] || fail "lock kept"

# The remedy of a slot above the default must be able to reach that slot again.
setup never_boots_third_slot
hold -3 me
touch "$FAKE/pm_broken"
EMU_BOOT_TIMEOUT_SECONDS=1 run acquire me
equals "$status" 4 status
contains "$err" "EMU_SLOTS=3 EMU_SKIP_BOOT=1 bash tools/emulator_slot.sh acquire me"
contains "$err" 'Only if it prints "SLOT=3 SERIAL=emulator-5558"'
contains "$err" "bash tools/emulator_slot.sh release 3 me"

setup never_boots_with_emu_slots
touch "$FAKE/pm_broken"
EMU_SLOTS=3 EMU_BOOT_TIMEOUT_SECONDS=1 run acquire me
contains "$err" "EMU_SLOTS=3 EMU_SKIP_BOOT=1 bash tools/emulator_slot.sh acquire me"

setup devices_fails
echo 99 > "$FAKE/devices_failures"
run acquire me
equals "$status" 4 status
equals "$(count ' devices$')" 3 "device listings"
contains "$err" "could not list devices"
[ ! -f "$FAKE/emulator_started" ] || fail "started an emulator on an unknown device list"
[ ! -d "$FAKE/locks/.emulator-lock" ] || fail "lock kept"

setup devices_fails_once
echo 1 > "$FAKE/devices_failures"
run acquire me
equals "$status" 0 status
equals "$(count ' devices$')" 2 "device listings"
[ ! -f "$FAKE/emulator_started" ] || fail "started an emulator although adb lists the serial"

setup release_by_other
hold "" issue-16
before="$(cat "$FAKE/locks/.emulator-lock/owner")"
for other in someone issue-1 issue-166; do
    run release 1 "$other"
    equals "$status" 1 "status for $other"
    equals "$(cat "$FAKE/locks/.emulator-lock/owner" 2>/dev/null)" "$before" "owner file after $other"
done

setup release_by_owner
hold "" issue-16
run release 1 issue-16
equals "$status" 0 status
[ ! -d "$FAKE/locks/.emulator-lock" ] || fail "lock kept"

setup bad_owner
for bad in "two words" ""; do
    EMU_SKIP_BOOT=1 run acquire "$bad"
    equals "$status" 1 "status for '$bad'"
done
[ ! -d "$FAKE/locks/.emulator-lock" ] || fail "lock taken"

# A held slot above $EMU_SLOTS (taken when the default was 3) is returned, not doubled.
setup held_above_default
hold -3 me
EMU_SKIP_BOOT=1 run acquire me
equals "$status" 0 status
equals "$(last_line)" "SLOT=3 SERIAL=emulator-5558" "last line"
[ ! -d "$FAKE/locks/.emulator-lock" ] || fail "took a second slot"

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
    bash -c 'source "$1" acquire me > /dev/null 2>&1; echo "$? $ANDROID_SERIAL $EMU_SLOT $ADB $(compgen -A function _emu | wc -l)"; bash -c '\''echo "$ANDROID_SERIAL $EMU_SLOT $ADB"'\''' test "$script")"
adb_path="$tmp/sdk/platform-tools/adb"
equals "$(echo $left)" "0 emulator-5554 1 $adb_path 0 emulator-5554 1 $adb_path" \
    "status, leftover functions and exported variables"

overlay_calls() { sed -n 's/^.* shell cmd overlay \(disable\|enable\) --user 0 /\1 /p' "$FAKE/calls"; }
one_cycle="disable com.android.internal.emulation.pixel_8
disable com.android.systemui.emulation.pixel_8
enable com.android.internal.emulation.pixel_8
enable com.android.systemui.emulation.pixel_8"
# The acquire succeeded and handed out slot 1.
acquired() {
    equals "$status" 0 status
    equals "$(last_line)" "SLOT=1 SERIAL=emulator-5554" "last line"
    pinned_to emulator-5554
}

setup cutout_fine
run acquire me
acquired
equals "$(count 'shell dumpsys window displays$')" 1 "cutout checks"
equals "$(count 'cmd overlay')" 0 "overlay calls"
lacks "$err" cutout

setup cutout_repaired
echo 0 > "$FAKE/cutout"
touch "$FAKE/repairable"
EMU_CUTOUT_WAIT_SECONDS=2 run acquire me
acquired
equals "$(overlay_calls)" "$one_cycle" "overlay calls"
equals "$(count 'shell dumpsys window displays$')" 2 "cutout checks"
lacks "$err" WARNING
# The ANR check comes after the overlay restart, which can provoke a dialog.
[ "$(grep -n 'cmd overlay' "$FAKE/calls" | tail -n 1 | cut -d: -f1)" -lt "$(grep -n hide_error_dialogs "$FAKE/calls" | cut -d: -f1)" ] || fail "ANR check before the cutout repair"

setup cutout_not_repaired
echo 0 > "$FAKE/cutout"
run acquire me
acquired
equals "$(overlay_calls)" "$one_cycle" "overlay calls"
contains "$err" "WARNING: emulator-5554 still has no display cutout"

setup cutout_disable_fails
echo 0 > "$FAKE/cutout"
touch "$FAKE/disable_broken"
run acquire me
acquired
equals "$(overlay_calls)" "$one_cycle" "overlay calls"

setup cutout_no_overlay
echo 0 > "$FAKE/cutout"
touch "$FAKE/no_overlay"
run acquire me
acquired
equals "$(count 'cmd overlay list$')" 1 "overlay listings"
equals "$(overlay_calls)" "" "overlay calls"
lacks "$err" WARNING

# A listed overlay that is off is what an unfinished repair leaves behind.
setup cutout_interrupted_repair
echo 0 > "$FAKE/cutout"
touch "$FAKE/repairable" "$FAKE/off_internal" "$FAKE/off_systemui"
run acquire me
acquired
equals "$(overlay_calls)" "$one_cycle" "overlay calls"
[ ! -f "$FAKE/off_internal" ] && [ ! -f "$FAKE/off_systemui" ] || fail "overlay left off"
lacks "$err" WARNING

setup cutout_enable_fails_once
echo 0 > "$FAKE/cutout"
touch "$FAKE/repairable"
echo 1 > "$FAKE/enable_failures"
run acquire me
acquired
equals "$(count 'overlay enable .*com.android.internal')" 2 "enables of the internal overlay"
equals "$(count 'overlay enable .*com.android.systemui')" 1 "enables of the systemui overlay"
[ ! -f "$FAKE/off_internal" ] || fail "overlay left off"
lacks "$err" WARNING

setup cutout_enable_always_fails
echo 0 > "$FAKE/cutout"
touch "$FAKE/repairable"
echo 99 > "$FAKE/enable_failures"
run acquire me
acquired
equals "$(count 'overlay enable')" 4 "enables"
for part in internal systemui; do
    contains "$err" "WARNING: could not enable com.android.$part.emulation.pixel_8 on emulator-5554; run: \"$tmp/sdk/platform-tools/adb\" -s emulator-5554 shell cmd overlay enable --user 0 com.android.$part.emulation.pixel_8"
done
contains "$err" "WARNING: emulator-5554 still has no display cutout"
[ -f "$FAKE/off_internal" ] && [ -f "$FAKE/off_systemui" ] || fail "the fake did not keep the overlays off"
# The next acquire finishes the job.
rm "$FAKE/enable_failures"
run acquire me
acquired
[ ! -f "$FAKE/off_internal" ] && [ ! -f "$FAKE/off_systemui" ] || fail "overlay left off"
lacks "$err" WARNING

setup cutout_other_avd
echo 0 > "$FAKE/cutout"
EMU_AVD=Pixel_7_API_36 run acquire me
acquired
equals "$(count 'window displays')" 0 "cutout checks"
equals "$(count 'cmd overlay')" 0 "overlay calls"

setup cutout_slot_copy
hold "" someone
echo 0 > "$FAKE/cutout"
touch "$FAKE/repairable"
run acquire me
equals "$(last_line)" "SLOT=2 SERIAL=emulator-5556" "last line"
equals "$(overlay_calls)" "$one_cycle" "overlay calls"
pinned_to emulator-5556

for broken in displays_broken displays_garbled overlay_list_broken; do
    setup "cutout_$broken"
    echo 0 > "$FAKE/cutout"
    touch "$FAKE/$broken"
    run acquire me
    acquired
    equals "$(overlay_calls)" "" "overlay calls"
    contains "$err" "WARNING: cannot check the display cutout of emulator-5554"
done

setup cutout_recheck_fails
echo 0 > "$FAKE/cutout"
touch "$FAKE/repairable" "$FAKE/recheck_broken"
run acquire me
acquired
contains "$err" "WARNING: emulator-5554 still has no display cutout"

if [ "$failures" -ne 0 ]; then
    echo "$failures failure(s)"
    exit 1
fi
echo "emulator_slot tests passed"
