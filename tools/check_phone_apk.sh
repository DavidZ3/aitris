#!/usr/bin/env bash
# Fails unless the APK can replace the one on the owner's phone and is not debuggable (ADR 0021).
#
#   bash tools/check_phone_apk.sh app/build/outputs/apk/release/app-release.apk
#
# Needs ANDROID_HOME (the SDK, for its newest build-tools) and a Java for apksigner (JAVA_HOME).
set -euo pipefail

# The certificate and id of the installed app. Another value means an uninstall, which erases data.
# The id keeps the old name of the project for that reason.
CERTIFICATE=6df16d2371012e2dcdd36baad7a2fe42a9f9c267b793546182b0c34991382c23
PACKAGE=dev.stackfall
# What the home screen icon starts: the alias in the manifest, under the old class name.
LAUNCHER=dev.stackfall.MainActivity

fail() { echo "check_phone_apk: $1" >&2; exit 1; }

apk=${1:?usage: check_phone_apk.sh <apk>}
[ -f "$apk" ] || fail "no such file: $apk"
tools=$(ls -d "${ANDROID_HOME:?set ANDROID_HOME to the Android SDK}"/build-tools/* | sort -V | tail -n 1)
apksigner=$tools/apksigner
if [ -f "$apksigner.bat" ]; then apksigner=$apksigner.bat; fi

badging=$("$tools/aapt2" dump badging "$apk" | tr -d '\r')
grep -q "^package: name='$PACKAGE' " <<< "$badging" || fail "the application id is not $PACKAGE"
# In CI the menu has to show the number of the release this APK goes into.
if [ -n "${GITHUB_RUN_NUMBER:-}" ]; then
  grep -q "^package: .* versionName='0.1.$GITHUB_RUN_NUMBER'" <<< "$badging" ||
    fail "the version is not 0.1.$GITHUB_RUN_NUMBER"
fi
if grep -q '^application-debuggable' <<< "$badging"; then fail "$apk is debuggable"; fi
# aapt2's badging does not list an alias as launchable, so read the manifest: the launcher category has
# to stand inside the element of that name.
"$tools/aapt2" dump xmltree --file AndroidManifest.xml "$apk" | tr -d '\r' |
    awk -v name="=\"$LAUNCHER\" " '
        /E: (activity|activity-alias|provider|receiver|service) / { ours = 0 }
        /:name\(/ && index($0, name) { ours = 1 }
        ours && /"android.intent.category.LAUNCHER"/ { found = 1 }
        END { exit !found }' || fail "the launcher entry is not $LAUNCHER"
[ "$("$tools/aapt2" dump xmltree --file AndroidManifest.xml "$apk" | grep -c '="android.intent.category.LAUNCHER"')" = 1 ] ||
    fail "there is not exactly one launcher entry"

certificates=$("$apksigner" verify --print-certs "$apk" | tr -d '\r' | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)
[ "$certificates" = "$CERTIFICATE" ] || fail "signed with '$certificates', not $CERTIFICATE"

echo "check_phone_apk: ok, $(head -n 1 <<< "$badging" | cut -d' ' -f2-4), not debuggable"
