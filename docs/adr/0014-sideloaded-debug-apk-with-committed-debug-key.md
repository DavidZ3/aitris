# 0014. Distribution: sideloaded debug APK signed with a committed debug key

Status: Accepted (the build type that CI publishes is superseded by [0021](0021-phone-build-is-a-non-debuggable-release-apk.md))

References: PLAN.md M6 and "Dropped", #122, #124, #125; #46, #47, #56, #96 closed as not planned.

## Context

The only user is the owner, on one phone. A Play Store release was dropped. Each green build on
`main` should be installable from the phone in a few taps, over the previous build, keeping saved data.

## Decision

- CI (`.github/workflows/ci.yml`) builds the APK on every push to `main` (a debug build until 0021) and keeps it
  as an artifact for 30 days. A separate `release` job, the only one with `contents: write`, publishes it as
  `aitris.apk` in a release of its own (tag `build-<run number>`), marked as the latest release
  (`tools/publish_release.sh`). Until #237 it replaced one rolling `latest` prerelease, which left no download at all
  when GitHub failed between the delete and the create. The newest three builds are kept.
- Both build types are signed with `app/debug.keystore`, committed to the repo (standard debug
  passwords in `app/build.gradle.kts`, re-included by `!app/debug.keystore` in `.gitignore`), so
  every CI and local build has the same certificate and installs over the previous one.
- The owner installs from the Releases page on the phone (README.md "Install on your phone").

## Alternatives considered

- **Play Store (internal testing track).** Automatic updates and crash reports in Play Console;
  needs a developer account, an upload key, policy compliance and review time (#47 dropped).
- **Signed release APKs with a private upload key** (#44 implemented the config, #46 and #56 dropped,
  #145 removed it).
  Smaller, R8-optimized builds; a secret to manage in CI and no benefit for one user.
- **Firebase App Distribution.** Update notifications and tester management; adds Google services
  and an account.
- **Per-machine debug keys (Android default).** No key in the repo, but CI and local builds have
  different certificates, so switching sources forces an uninstall, which erases data
  (`allowBackup="false"`).

## Consequences

- One-tap installs that keep data; the first install after #124 needed a one-time uninstall.
- The signing key is in the repository, so whoever can read the repository can build an APK signed
  with it, and Android installs that APK as an update over the owner's sideloaded app (same package,
  same certificate), with access to its saved data. While the repository is public, that is anyone.
  The attacker still has to get the owner to install their APK; what mitigates it is that the owner
  installs only from the releases of this repository, which only the CI `release` job
  writes. What would remove it: a private repository (narrows it to collaborators), or a key kept
  outside the repository and held as a CI secret (removes it; local builds would then need the key
  or an uninstall to switch). Accepted for a personal game with no account or payment data.
- The shipped build was a debug build. [0021](0021-phone-build-is-a-non-debuggable-release-apk.md)
  replaces it with a non-debuggable release APK signed with the same key (#226); the key and the
  releases stay as described here.
- `versionCode` stays 1, so the phone cannot show which commit is installed; #143 proposes a build SHA
  and a run-number version code. With a rising version code Android refuses to go back to one of the older
  builds that are kept, unless the app is uninstalled, which erases its data. The run number in `versionName`
  alone shows the build and keeps the way back.
- The run number orders the builds. Renaming `ci.yml` restarts it, and then nothing is published until it has
  passed the newest release, with a green job.
