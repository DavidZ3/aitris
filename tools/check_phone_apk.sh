#!/usr/bin/env bash
# Fails unless the APK can replace the one on the owner's phone and is not debuggable (ADR 0021).
#
#   bash tools/check_phone_apk.sh app/build/outputs/apk/release/app-release.apk
#
# Needs ANDROID_HOME (the SDK, for its newest build-tools) and a Java for apksigner (JAVA_HOME).
set -euo pipefail

# The certificate and id of the installed app. Another value means an uninstall, which erases data.
CERTIFICATE=6df16d2371012e2dcdd36baad7a2fe42a9f9c267b793546182b0c34991382c23
PACKAGE=dev.stackfall

fail() { echo "check_phone_apk: $1" >&2; exit 1; }

apk=${1:?usage: check_phone_apk.sh <apk>}
[ -f "$apk" ] || fail "no such file: $apk"
tools=$(ls -d "${ANDROID_HOME:?set ANDROID_HOME to the Android SDK}"/build-tools/* | sort -V | tail -n 1)
apksigner=$tools/apksigner
if [ -f "$apksigner.bat" ]; then apksigner=$apksigner.bat; fi

badging=$("$tools/aapt2" dump badging "$apk" | tr -d '\r')
grep -q "^package: name='$PACKAGE' " <<< "$badging" || fail "the application id is not $PACKAGE"
if grep -q '^application-debuggable' <<< "$badging"; then fail "$apk is debuggable"; fi

certificates=$("$apksigner" verify --print-certs "$apk" | tr -d '\r' | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)
[ "$certificates" = "$CERTIFICATE" ] || fail "signed with '$certificates', not $CERTIFICATE"

echo "check_phone_apk: ok, $(head -n 1 <<< "$badging" | cut -d' ' -f2-4), not debuggable"
