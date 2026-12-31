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
- No R8, no resource shrinking, no obfuscation: serialization and saved data behave as in the debug build.
- CI builds both types. It publishes the release APK as `stackfall.apk` in the `latest` prerelease and
  fails when `tools/check_phone_apk.sh` finds it debuggable or signed with another certificate.
- The `debug` build type stays what the instrumented tests and agents run.

## Alternatives considered

- **`isDebuggable = false` on `debug`.** One line, but tests and Android Studio lose the debuggable
  build, and the tooling stays in the APK.
- **A third build type.** One more variant to build and lint, while `release` was unused.
- **R8 as well.** Smaller and faster, but it can strip serializers, which shows only at run time (#96).
  It can follow if a measurement asks for it.

Measured on the emulator with a loaded host, debug against release of the same commit, process CPU
time (four windows each, the values that repeated): a falling piece for 10 s, 1060 to 1180 ms against
650 to 790 ms; twelve sideways swipes in 8 s, 2190 to 2230 ms against 1520 to 1580 ms. Frame counts
were the same. This says nothing about the phone or its battery, which are not measured yet.

## Consequences

- The instrumented tests do not run against the published variant. It has the same code and no
  shrinking; a change to the release build type needs a check by hand.
- `run-as` and the debugger do not work on the phone build. To read its data, install the debug APK
  over it.
- CI takes longer (the release packaging and `lintVitalRelease`).
- The libraries' baseline profiles are packaged in the release APK. No dependency was added for them;
  `androidx.profileinstaller` comes with the libraries, and Android compiles with the profile later,
  in its own background step.
