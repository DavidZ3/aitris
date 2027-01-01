#!/usr/bin/env bash
# Emulator slots shared by parallel agents (see AGENTS.md section 4).
#
#   bash tools/emulator_slot.sh acquire <owner>     (or: source tools/emulator_slot.sh acquire <owner>)
#       Takes the first free slot (slot 1, 2, ... up to $EMU_SLOTS, default 2), polling every
#       20 s and giving up after 90 minutes. Writes "<owner> <date>" to the lock's owner file,
#       boots the slot's emulator if adb does not list its serial, waits until
#       sys.boot_completed is 1 and `pm path android` reports a package (so the first connected
#       run cannot start before PackageManager is up), checks the display cutout (below), clears
#       ANR dialogs (below), and prints
#       SLOT=<k> SERIAL=<serial>  as the LAST line of stdout (progress goes to
#       stderr). When sourced it also exports EMU_SLOT, ANDROID_SERIAL and ADB.
#       A second acquire by the same owner returns the slot that owner already holds (also one
#       above $EMU_SLOTS), never a second one.
#       If anything fails after the lock was taken, the lock is released again.
#       Display cutout (slots of the Pixel 8 AVD and its copies): when the top inset is 0 and the
#       overlay com.android.internal.emulation.pixel_8 is listed (on or off), it turns that overlay
#       and its systemui twin off and on once. A failed enable is tried twice, then a WARNING gives
#       the command. A WARNING also says when the inset is still 0 or cannot be read.
#       ANR dialogs: it sets `settings put global hide_error_dialogs 1`, and while an
#       "Application Not Responding" window has focus it makes up to 3 tries: first it
#       force-stops the named package (for `system` it taps Wait), then it taps Wait (a dialog
#       can outlive its process). If the dialog stays, or the focus cannot be
#       read, it prints a WARNING and hands the slot out anyway.
#       Animations: it sets the three animation scales to 1, because a killed test run can leave them
#       at 0. If that fails, it prints a WARNING and hands the slot out anyway.
#       Every adb call is pinned with -s emulator-NNNN; any other serial is refused. The script
#       never kills an emulator.
#   bash tools/emulator_slot.sh release <slot> <owner>
#       Removes the lock of <slot> only when its owner file names <owner>. The emulator keeps
#       running (booting costs minutes).
#
# Status: 0 ok, 1 usage or other error, 3 no free slot before the give-up time, 4 emulator did
# not boot or adb could not list devices (the lock is released). The script never changes shell
# options and never calls exit
# when sourced; all failures are return codes, so under `set -e` write
#   source tools/emulator_slot.sh acquire me || { echo "no slot"; exit 1; }
#
# Slot k: lock dir /c/dev/.emulator-lock (k=1) or /c/dev/.emulator-lock-k, port 5552+2k,
# serial emulator-<port>, AVD Pixel_8_API_36 (k=1) or Pixel_8_API_36_<letter> (b, c, ...).
#
# Overridable (tests): EMU_LOCK_BASE (/c/dev), EMU_SLOTS (2), EMU_POLL_SECONDS (20),
# EMU_GIVE_UP_SECONDS (5400), EMU_BOOT_TIMEOUT_SECONDS (600), EMU_AVD (Pixel_8_API_36),
# EMU_ADB_TIMEOUT_SECONDS (30, per adb call), EMU_ANR_WAIT_SECONDS (2, after a dismissal),
# EMU_CUTOUT_WAIT_SECONDS (4, after the overlays are turned off, and again after on),
# EMU_SKIP_BOOT=1 (take the lock only, never touch adb or the emulator).
# Tests: bash tools/test_emulator_slot.sh (fake adb, no device needed).

_emu_lock_dir() {  # $1 = slot
    if [ "$1" = 1 ]; then
        printf '%s\n' "${EMU_LOCK_BASE:-/c/dev}/.emulator-lock"
    else
        printf '%s\n' "${EMU_LOCK_BASE:-/c/dev}/.emulator-lock-$1"
    fi
}

_emu_port() { printf '%s\n' $((5552 + 2 * $1)); }

_emu_owner_of() {  # $1 = lock dir; prints the first word of its owner file
    local line=""
    [ -f "$1/owner" ] && read -r line < "$1/owner"
    printf '%s\n' "${line%% *}"
}

# Slot 1 uses the AVD itself; slot k>1 uses "<avd>_<letter>" (b for 2, c for 3, ...), a copy of
# the base AVD's config.ini. One writable AVD cannot run twice, and avdmanager is not installed.
# The copy is made once and never refreshed: after changing the base AVD, delete
# ~/.android/avd/<avd>_<letter>.* so it is recreated. First boot of a new AVD takes ~3 minutes.
_emu_avd_for() {  # $1 = slot
    local avd="${EMU_AVD:-Pixel_8_API_36}" letter
    if [ "$1" = 1 ]; then
        printf '%s\n' "$avd"
    else
        letter="$(printf "\\$(printf '%03o' $((96 + $1)))")"
        printf '%s\n' "${avd}_${letter}"
    fi
}

_emu_ensure_avd() {  # $1 = base AVD, $2 = copy name
    local home="${ANDROID_AVD_HOME:-$HOME/.android/avd}" base="$1" copy="$2" winpath
    [ -f "$home/$copy.ini" ] && return 0
    if [ ! -f "$home/$base.avd/config.ini" ]; then
        echo "emulator_slot: AVD $base not found in $home" >&2
        return 1
    fi
    mkdir -p "$home/$copy.avd" || return 1
    sed -e "s/^AvdId=.*/AvdId=$copy/" -e "s/^avd.ini.displayname=.*/avd.ini.displayname=$copy/" \
        "$home/$base.avd/config.ini" > "$home/$copy.avd/config.ini" || return 1
    winpath="$(cygpath -w "$home/$copy.avd" 2>/dev/null || printf '%s' "$home/$copy.avd")"
    printf 'avd.ini.encoding=UTF-8\npath=%s\npath.rel=avd/%s.avd\ntarget=%s\n' \
        "$winpath" "$copy" "$(sed -n 's/^target=//p' "$home/$base.ini")" > "$home/$copy.ini"
}

_emu_start() {  # $1 = slot, $2 = sdk dir
    local avd log
    avd="$(_emu_avd_for "$1")"
    if [ "$1" != 1 ]; then
        _emu_ensure_avd "${EMU_AVD:-Pixel_8_API_36}" "$avd" || return 1
    fi
    log="${EMU_LOCK_BASE:-/c/dev}/.emulator-slot-$1.log"
    nohup "$2/emulator/emulator" -avd "$avd" -port "$(_emu_port "$1")" \
        -no-snapshot-save -no-boot-anim -no-window -gpu swiftshader_indirect \
        > "$log" 2>&1 < /dev/null &
    disown 2>/dev/null || true
}

# The only way this script calls adb: pinned to one emulator serial (never another device, such
# as a phone) and bounded in time, because `adb shell` can hang on a wedged system_server.
_emu_adb() {  # $1 = adb, $2 = serial, rest = adb arguments
    local adb="$1" serial="$2"
    case "$serial" in
        emulator-[0-9][0-9][0-9][0-9]) ;;
        *) echo "emulator_slot: refusing serial '$serial': not emulator-NNNN" >&2; return 1 ;;
    esac
    shift 2
    timeout "${EMU_ADB_TIMEOUT_SECONDS:-30}" "$adb" -s "$serial" "$@"
}

_emu_wait_boot() {  # $1 = adb, $2 = serial
    local start=$SECONDS limit="${EMU_BOOT_TIMEOUT_SECONDS:-600}"
    while true; do
        if [ "$(_emu_adb "$1" "$2" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] \
            && _emu_adb "$1" "$2" shell pm path android 2>/dev/null | tr -d '\r' | grep -q '^package:'; then
            return 0
        fi
        [ $((SECONDS - start)) -lt "$limit" ] || return 1
        sleep 2
    done
}

# Prints the process named by a focused "Application Not Responding" window, or nothing when no
# such window has focus. Fails when the focus cannot be read.
_emu_anr_in_focus() {  # $1 = adb, $2 = serial
    local dump
    dump="$(_emu_adb "$1" "$2" shell dumpsys window 2>/dev/null)" || return 1
    grep -q 'mCurrentFocus=' <<< "$dump" || return 1
    sed -n 's/.*mCurrentFocus=.*Application Not Responding: \([^}]*\)}.*/\1/p' <<< "$dump" \
        | head -n 1
}

# Taps the Wait button of the dialog on screen, found by its resource id.
_emu_press_wait() {  # $1 = adb, $2 = serial
    local file=/sdcard/emu_slot_ui.xml xml bounds x1 y1 x2 y2
    # One argument for the device shell, so Git Bash does not rewrite the /sdcard path.
    xml="$(_emu_adb "$1" "$2" shell "rm -f $file; uiautomator dump $file >/dev/null && cat $file" 2>/dev/null)" \
        || return 1
    bounds="$(tr '>' '\n' <<< "$xml" | sed -n 's/.*resource-id="android:id\/aerr_wait".* bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' | head -n 1)"
    [ -n "$bounds" ] || return 1
    read -r x1 y1 x2 y2 <<< "$bounds"
    _emu_adb "$1" "$2" shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
}

# Never fails: a slot with a dialog that cannot be cleared is still handed out, with a warning.
_emu_clear_anr() {  # $1 = adb, $2 = serial
    local name package tries=0
    _emu_adb "$1" "$2" shell settings put global hide_error_dialogs 1 >/dev/null 2>&1 \
        || echo "emulator_slot: WARNING: could not set hide_error_dialogs on $2" >&2
    while true; do
        if ! name="$(_emu_anr_in_focus "$1" "$2")"; then
            echo "emulator_slot: WARNING: cannot read the window focus of $2; an ANR dialog may be on screen" >&2
            return 0
        fi
        [ -n "$name" ] || return 0
        [ "$tries" -lt 3 ] || break
        tries=$((tries + 1))
        echo "emulator_slot: ANR dialog of '$name' on $2, dismissing it (try $tries of 3)" >&2
        package="${name%%:*}"
        # The name goes into a device shell command, so only a plain package name is used.
        case "$tries:$package" in
            1:system | *:"" | *[!A-Za-z0-9_.:]*) _emu_press_wait "$1" "$2" >/dev/null 2>&1 ;;
            1:*) _emu_adb "$1" "$2" shell am force-stop "$package" >/dev/null 2>&1 ;;
            # A dialog can outlive its process, and then only its Wait button closes it.
            *) _emu_press_wait "$1" "$2" >/dev/null 2>&1 ;;
        esac
        sleep "${EMU_ANR_WAIT_SECONDS:-2}"
    done
    echo "emulator_slot: WARNING: ANR dialog of '$name' is still on screen on $2" >&2
}

# Prints the top inset of the display cutout in pixels. Fails when it cannot be read.
_emu_cutout_top() {  # $1 = adb, $2 = serial
    local dump top
    dump="$(_emu_adb "$1" "$2" shell dumpsys window displays 2>/dev/null)" || return 1
    top="$(sed -n 's/.*mDisplayCutout=DisplayCutout{insets=Rect([0-9]*, \([0-9]*\) .*/\1/p' <<< "$dump" \
        | head -n 1)"
    [ -n "$top" ] && printf '%s\n' "$top"
}

# An emulator can run with its cutout overlay not in effect: the board then takes the full width and
# GameGesturesTest fails. Every system image lists the Pixel 8 overlay, so this applies only to the
# slots of the Pixel 8 AVD and its copies. Listed is enough, on or off: an overlay left off by an
# unfinished repair is turned on by the next one. Never fails, like _emu_clear_anr.
_emu_check_cutout() {  # $1 = adb, $2 = serial, $3 = AVD of the slot
    local top list part overlay
    case "$3" in
        Pixel_8_API_36 | Pixel_8_API_36_[a-z]) ;;
        *) return 0 ;;
    esac
    # The top inset only: the app is portrait only.
    if top="$(_emu_cutout_top "$1" "$2")"; then
        [ "$top" = 0 ] || return 0
        if list="$(_emu_adb "$1" "$2" shell cmd overlay list 2>/dev/null)"; then
            grep -qxE '\[[x ]\] com\.android\.internal\.emulation\.pixel_8' <<< "${list//$'\r'/}" || return 0
            echo "emulator_slot: no display cutout on $2, turning its overlays off and on" >&2
            for part in internal systemui; do
                _emu_adb "$1" "$2" shell cmd overlay disable --user 0 \
                    "com.android.$part.emulation.pixel_8" >/dev/null 2>&1
            done
            sleep "${EMU_CUTOUT_WAIT_SECONDS:-4}"
            for part in internal systemui; do
                overlay="com.android.$part.emulation.pixel_8"
                _emu_adb "$1" "$2" shell cmd overlay enable --user 0 "$overlay" >/dev/null 2>&1 \
                    || _emu_adb "$1" "$2" shell cmd overlay enable --user 0 "$overlay" >/dev/null 2>&1 \
                    || echo "emulator_slot: WARNING: could not enable $overlay on $2; run: \"$1\" -s $2 shell cmd overlay enable --user 0 $overlay" >&2
            done
            sleep "${EMU_CUTOUT_WAIT_SECONDS:-4}"
            top="$(_emu_cutout_top "$1" "$2")" && [ "$top" != 0 ] && return 0
            echo "emulator_slot: WARNING: $2 still has no display cutout; GameGesturesTest will fail on it" >&2
            return 0
        fi
    fi
    echo "emulator_slot: WARNING: cannot check the display cutout of $2" >&2
}

# A test run that was killed can leave the emulator without animations (tools/full_run.sh turns them
# off while it runs). Sets all three scales back to 1. Never fails, like _emu_clear_anr.
_emu_reset_animations() {  # $1 = adb, $2 = serial
    _emu_adb "$1" "$2" shell 'rc=0; for s in window_animation transition_animation animator_duration; do settings put global ${s}_scale 1 || rc=1; done; exit $rc' >/dev/null 2>&1 \
        || echo "emulator_slot: WARNING: could not set the animation scales of $2 back to 1" >&2
}

# Boots the emulator of slot $1 if needed, checks its display cutout, clears ANR dialogs and sets the
# animation scales back.
_emu_ensure_booted() {  # $1 = slot, $2 = adb, $3 = sdk, $4 = owner
    local serial="emulator-$(_emu_port "$1")"
    local listing tries=1 slots="${EMU_SLOTS:-2}" prefix=""
    # A failed or timed out `adb devices` says nothing about the emulator: starting one then
    # could put a second emulator on the same port.
    until listing="$(_emu_adb "$2" "$serial" devices)"; do
        if [ "$tries" -ge 3 ]; then
            echo "emulator_slot: adb could not list devices in $tries tries; not starting an emulator" >&2
            return 1
        fi
        tries=$((tries + 1))
        sleep 2
    done
    if ! grep -q "^$serial[[:space:]]" <<< "$listing"; then
        _emu_start "$1" "$3" || return 1
    fi
    if ! _emu_wait_boot "$2" "$serial"; then
        # The re-take must be able to reach this slot again.
        [ "$1" -gt "$slots" ] && slots="$1"
        if [ -n "${EMU_SLOTS:-}" ] || [ "$slots" != 2 ]; then prefix="EMU_SLOTS=$slots "; fi
        cat >&2 <<EOM
emulator_slot: $serial did not finish booting within ${EMU_BOOT_TIMEOUT_SECONDS:-600}s. If adb lists it,
emulator_slot: its system_server may be crash-looping. Nothing was killed; the slot lock is released.
emulator_slot: Remedy (never emu kill a slot you do not hold): take the slot again with
emulator_slot:   ${prefix}EMU_SKIP_BOOT=1 bash tools/emulator_slot.sh acquire $4
emulator_slot: Only if it prints "SLOT=$1 SERIAL=$serial", run
emulator_slot:   "$2" -s $serial emu kill
emulator_slot:   bash tools/emulator_slot.sh release $1 $4
emulator_slot: and acquire again. If it prints another slot, do not kill: release that one with
emulator_slot:   bash tools/emulator_slot.sh release <slot it printed> $4
emulator_slot: and report it.
EOM
        return 1
    fi
    _emu_check_cutout "$2" "$serial" "$(_emu_avd_for "$1")"
    _emu_clear_anr "$2" "$serial"
    _emu_reset_animations "$2" "$serial"
}

_emu_acquire() {
    local owner="${1:-}" slots="${EMU_SLOTS:-2}" poll="${EMU_POLL_SECONDS:-20}"
    local give_up="${EMU_GIVE_UP_SECONDS:-5400}" waited=0 n lock slot="" sdk adb serial
    case "$owner" in
        ""|*[[:space:]]*) echo "usage: emulator_slot.sh acquire <owner> (no spaces)" >&2; return 1 ;;
    esac
    case "$slots" in
        [1-9]) ;;
        *) echo "emulator_slot: EMU_SLOTS must be 1 to 9" >&2; return 1 ;;
    esac
    sdk="${LOCALAPPDATA:+$LOCALAPPDATA/Android/Sdk}"
    sdk="${ANDROID_SDK_ROOT:-${sdk:-$HOME/AppData/Local/Android/Sdk}}"
    adb="$sdk/platform-tools/adb"

    while [ -z "$slot" ]; do
        for ((n = 1; n <= 9; n++)); do   # an owner that holds any slot gets it back
            if [ "$(_emu_owner_of "$(_emu_lock_dir "$n")")" = "$owner" ]; then
                slot="$n"
                echo "emulator_slot: $owner already holds slot $n" >&2
                break
            fi
        done
        if [ -z "$slot" ]; then
            for ((n = 1; n <= slots; n++)); do
                lock="$(_emu_lock_dir "$n")"
                if mkdir "$lock" 2>/dev/null; then
                    printf '%s %s\n' "$owner" "$(date)" > "$lock/owner"
                    slot="$n"
                    break
                fi
            done
        fi
        if [ -z "$slot" ]; then
            if [ "$waited" -ge "$give_up" ]; then
                echo "emulator_slot: no free slot after ${give_up}s, giving up" >&2
                return 3
            fi
            if [ $((waited % 60)) -eq 0 ]; then
                for ((n = 1; n <= slots; n++)); do
                    echo "emulator_slot: slot $n busy: $(cat "$(_emu_lock_dir "$n")/owner" 2>/dev/null)" >&2
                done
            fi
            sleep "$poll"
            waited=$((waited + poll))
        fi
    done

    serial="emulator-$(_emu_port "$slot")"
    echo "emulator_slot: $owner holds slot $slot ($serial) after ${waited}s" >&2
    if [ "${EMU_SKIP_BOOT:-0}" != 1 ] && ! _emu_ensure_booted "$slot" "$adb" "$sdk" "$owner"; then
        _emu_release "$slot" "$owner" >&2
        return 4
    fi
    export EMU_SLOT="$slot" ANDROID_SERIAL="$serial" ADB="$adb"
    printf 'SLOT=%s SERIAL=%s\n' "$slot" "$serial"
}

_emu_release() {  # $1 = slot, $2 = owner
    local lock
    case "${1:-}" in
        [1-9]) ;;
        *) echo "usage: emulator_slot.sh release <slot> <owner>" >&2; return 1 ;;
    esac
    if [ -z "${2:-}" ]; then
        echo "usage: emulator_slot.sh release <slot> <owner>" >&2
        return 1
    fi
    lock="$(_emu_lock_dir "$1")"
    if [ "$(_emu_owner_of "$lock")" != "$2" ]; then
        echo "emulator_slot: slot $1 is not held by $2, leaving it alone" >&2
        return 1
    fi
    rm -rf "$lock"
    echo "emulator_slot: released slot $1"
    if [ "${EMU_SLOT:-}" = "$1" ]; then
        unset EMU_SLOT
    fi
}

_emu_main() {
    case "${1:-}" in
        acquire) _emu_acquire "${2:-}" ;;
        release) _emu_release "${2:-}" "${3:-}" ;;
        *) echo "usage: emulator_slot.sh acquire <owner> | release <slot> <owner>" >&2; return 1 ;;
    esac
}

_emu_main "$@"
_emu_rc=$?
unset -f _emu_main _emu_acquire _emu_release _emu_ensure_booted _emu_wait_boot _emu_start \
    _emu_adb _emu_anr_in_focus _emu_press_wait _emu_clear_anr _emu_reset_animations _emu_cutout_top _emu_check_cutout \
    _emu_ensure_avd _emu_avd_for _emu_owner_of _emu_port _emu_lock_dir
if [ "${BASH_SOURCE[0]}" = "$0" ]; then
    exit "$_emu_rc"
fi
eval "unset _emu_rc; return $_emu_rc"
