# 0021. The phone gets a non-debuggable release APK, without R8

Status: Accepted

References: #226, PR #220 (first measurement), #96 (R8, dropped). Changes part of [0014](0014-sideloaded-debug-apk-with-committed-debug-key.md).

## Context

The APK on the owner's phone was the debug build (0014). Android compiles a debuggable app with fewer
optimizations, so every frame cost more CPU time than the code needs, on the only device that counts,
and playtests of feel judged the slower build. `debugImplementation` also put two exported tooling
activities into the shipped manifest.

## Decision

- The phone build is the `release` build type: `./gradlew assembleRelease`, APK in
  `app/build/outputs/apk/release/app-release.apk`.
- It keeps the application id, `versionCode` and the committed `app/debug.keystore`, so it installs
  over a debug APK (and a debug APK over it) and keeps the saved data.
- No R8 and no resource shrinking. Code, class names and resource names are not obfuscated (AGP only
  shortens resource file paths inside the APK), so serialization and saved data behave as in the debug build.
- CI builds both types. It publishes the release APK as `aitris.apk` in the latest release and
  fails when `tools/check_phone_apk.sh` finds it debuggable, signed with another certificate, or with another
  application id or launcher name than the installed app (#230).
- The `debug` build type stays what the instrumented tests and agents run.
- The guard that keeps device tasks off the owner's phone covers the release tasks. CI checks every device
  task with `tools/device_guard_test.gradle`, which runs the guard and never the work of the task.

## Alternatives considered

- **`isDebuggable = false` on `debug`.** One line, but tests and Android Studio lose the debuggable
  build, and the tooling stays in the APK.
- **A third build type.** One more variant to build and lint, while `release` was unused.
- **R8 as well.** Smaller and faster, but it can strip serializers, which shows only at run time (#96).
  It can follow if a measurement asks for it.

## Consequences

Measured on the emulator with a loaded host, debug against release of the same commit, process CPU
time, four windows each, in the order measured:

| State | Debug | Release |
|---|---|---|
| A falling piece, 10 s | 1670, 1060, 1180, 1060 ms | 710, 650, 790, 720 ms |
| Twelve sideways swipes, 8 s | 2190, 1780, 2220, 2230 ms | 1520, 1530, 1570, 1580 ms |

Two debug values are far from the other three of their row and did not repeat: 1670 ms (the first
window of the run, at the highest load) and 1780 ms (no cause found). Every release value is below
every debug value of its row. Frame counts were about the same (10 to 11 falling; swipes 71 to 75
debug, 73 to 78 release). This says nothing about the phone or its battery: that measurement is part
of the owner's playtest (#26).

- The instrumented tests do not run against the published variant. It has the same code and no
  shrinking; a change to the release build type needs a check by hand.
- `run-as` and the debugger do not work on the phone build. To read its data, install the debug APK
  over it.
- CI takes longer (the release packaging and `lintVitalRelease`).
- The libraries' baseline profiles are packaged in the release APK. No dependency was added for them;
  `androidx.profileinstaller` comes with the libraries, and Android compiles with the profile later,
  in its own background step.
