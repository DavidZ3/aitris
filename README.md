# Airis

[![CI](https://github.com/DavidZ3/stackfall/actions/workflows/ci.yml/badge.svg)](https://github.com/DavidZ3/stackfall/actions/workflows/ci.yml)

A falling-block puzzle game for Android, written in Kotlin with Jetpack Compose.
The game is called Airis; the code, package and repository still use the name Stackfall.

Planning: see [PLAN.md](PLAN.md) for the design and architecture.
Work is tracked in [GitHub milestones](https://github.com/DavidZ3/stackfall/milestones)
and [issues](https://github.com/DavidZ3/stackfall/issues).

## Building

Requirements: Android Studio (for its bundled JDK 21 and the Android SDK).

Command-line builds must use Android Studio's JDK, not the `java` on PATH:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug
```

Git Bash: `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"` then `./gradlew assembleDebug`.

The first build downloads Gradle 9.6.0 and Android SDK platform 37.2 automatically.
The debug APK ends up in `app/build/outputs/apk/debug/app-debug.apk`. It is the build for development and tests.

The APK for the phone is the release build (not debuggable, no R8, same signing key):
`./gradlew assembleRelease` writes `app/build/outputs/apk/release/app-release.apk`.

Useful tasks: `:engine:test`, `:app:testDebugUnitTest`, `test`, `lint`, `assembleDebug`.

### Running on the emulator

The instrumented tests and the UI checks need an emulator (AVD) named exactly `Pixel_8_API_36`. Create it in Android Studio's Device Manager: device **Pixel 8**, system image **API 36** (the Google Play x86_64 image).

The Git Bash and PowerShell blocks run the same steps in the same order.

Git Bash:

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
SDK="$LOCALAPPDATA/Android/Sdk"
export ANDROID_SERIAL=emulator-5554   # device tasks refuse to run without an emulator serial
"$SDK/emulator/emulator" -avd Pixel_8_API_36 -no-snapshot-save -no-boot-anim &
"$SDK/platform-tools/adb" wait-for-device
until [ "$("$SDK/platform-tools/adb" shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
./gradlew :app:connectedDebugAndroidTest
./gradlew installDebug
"$SDK/platform-tools/adb" shell am start -n dev.stackfall/.MainActivity
"$SDK/platform-tools/adb" emu kill
```

PowerShell:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SERIAL = "emulator-5554"   # device tasks refuse to run without an emulator serial
Start-Process "$sdk\emulator\emulator.exe" -ArgumentList "-avd Pixel_8_API_36 -no-snapshot-save -no-boot-anim"
& "$sdk\platform-tools\adb.exe" wait-for-device
while ((& "$sdk\platform-tools\adb.exe" shell getprop sys.boot_completed).Trim() -ne "1") { Start-Sleep -Seconds 2 }
.\gradlew.bat :app:connectedDebugAndroidTest
.\gradlew.bat installDebug
& "$sdk\platform-tools\adb.exe" shell am start -n dev.stackfall/.MainActivity
& "$sdk\platform-tools\adb.exe" emu kill
```

Wait for the boot to finish before running Gradle (a cold boot takes a few minutes). Run `adb emu kill` when you are done, because only one emulator should run at a time.

## Install on your phone

Every green CI run on `main` replaces the rolling prerelease `latest` on the
[Releases page](https://github.com/DavidZ3/stackfall/releases/tag/latest), which holds the release APK (not debuggable) as `stackfall.apk`.
The APK is signed with the committed `app/debug.keystore`, so every build has the same certificate and installs over the previous one.

The easiest route is the phone itself:

1. On the phone, open the Releases page above in the browser and tap **Latest build**.
2. Tap `stackfall.apk`. The first time, Android asks you to allow installs from that browser or file manager; allow it.
3. Install. If an older build signed with a different key is installed (the first install after #124), uninstall it first. This erases saved games once.

Other routes:

- Without a phone: open the latest green CI run on `main` in the [Actions tab](https://github.com/DavidZ3/stackfall/actions/workflows/ci.yml?query=branch%3Amain) (a GitHub login is needed) and download the `stackfall-apk` artifact (kept for 30 days). Unzip it to get `app-release.apk`.
- With USB: `adb install -r stackfall.apk` (or `app-release.apk` from the artifact), with adb on the PATH, USB debugging on, and the phone connected.
- With USB, using Gradle (owner only): device tasks (`connected*`, `device*`, `install*`, `uninstall*`; `./gradlew :app:guardedDeviceTasks` lists them) refuse to run unless `ANDROID_SERIAL` is an `emulator-NNNN` serial and no `--serial` option is given. To install on a phone, get its serial from `adb devices`, pin it and pass the override. Git Bash: `ANDROID_SERIAL=<phone serial> ./gradlew installRelease -Pairis.allowDevice=true`. PowerShell: `$env:ANDROID_SERIAL = "<phone serial>"; .\gradlew.bat installRelease "-Pairis.allowDevice=true"`, then `Remove-Item Env:ANDROID_SERIAL`.
