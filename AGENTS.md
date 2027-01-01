# Instructions for implementor agents

You are implementing one GitHub issue in this repo. Follow these steps exactly.

## 1. Before you write code

1. Read the whole issue:
   `gh issue view <number> --repo DavidZ3/aitris --json title,body,labels,milestone,state --jq '.title, .body'`.
   (Plain `gh issue view <number>` without `--json` fails on this machine with a "Projects
   (classic) is being deprecated" GraphQL error. Always pass `--json`. `gh pr edit` fails the
   same way; to change a PR body afterwards use
   `gh api -X PATCH repos/DavidZ3/aitris/pulls/<pr> -f body="..."`.)
2. Read every doc section the issue links to (`docs/ENGINE.md`, `docs/APP.md`).
   Those docs are the spec. Do not invent behavior that is not written down.
   Read [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for how the modules fit together, and follow the
   decision records in [docs/adr/](docs/adr/README.md); a change that contradicts an ADR needs a new ADR.
3. Check the issue's **Depends on** list. Every listed issue must be closed:
   `gh issue view <n> --repo DavidZ3/aitris --json state`. If one is still open, stop and
   report that you are blocked. Do not implement the dependency yourself.
4. Issues labeled `human` are not for you. Stop if you were given one.
5. If anything in the issue is ambiguous or contradicts the docs, stop and comment on the
   issue with your question (`gh issue comment`). Do not guess.

## 2. Environment (Windows machine)

- Gradle must run on Android Studio's bundled JDK 21. The `java` on PATH is Java 8 and
  will not work.
  - Git Bash: `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`
  - PowerShell: `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"`
- Android SDK: `C:\Users\david\AppData\Local\Android\Sdk` (referenced by `local.properties`,
  which is gitignored; create it if missing with
  `sdk.dir=C\:\\Users\\david\\AppData\\Local\\Android\\Sdk`).
- Run Gradle through the wrapper from the repo root: `./gradlew <task>` (Git Bash) or
  `.\gradlew.bat <task>` (PowerShell).
- Useful tasks: `:engine:test`, `:app:testDebugUnitTest`, `test`, `lint`, `assembleDebug`.
- Do not rely on `python` being available (on this machine it may be a Windows Store stub).
  Read test results from `build/test-results/**/TEST-*.xml` with `grep`, or from the Gradle output.

## 3. Doing the work

1. Work in your own git worktree so agents running at the same time never share a checkout.
   From `C:\dev\stackfall`:
   ```bash
   git fetch origin
   git worktree add ../stackfall-issue-<number> -b issue-<number>-<short-slug> origin/main
   cd ../stackfall-issue-<number>
   ```
   Create `local.properties` in the worktree (section 2). Do all work there. When your PR is
   open, leave the worktree in place (the owner removes it after merging).
2. Never change which branch `C:\dev\stackfall` itself has checked out, and never run `git pull`
   or `git merge` there. All worktrees share one repository, so a fetch you run can leave refs in
   `FETCH_HEAD` that a later plain `git pull` in the main checkout would merge into main.
3. Touch only the files the issue lists under **Files**. If you truly need another file,
   say why in the pull request.
4. Write the tests the issue lists. Where an issue gives exact expected values, use exactly
   those values. Prefer writing the test first, watching it fail, then implementing. When the
   class does not exist yet, a compile error ("Unresolved reference") counts as the failing
   step; do not write stubs just to get an assertion failure.
5. Do not edit `docs/ENGINE.md`, `docs/APP.md`, `PLAN.md` or this file unless the issue
   says so. If the spec is wrong, stop and comment on the issue.
6. Do not add dependencies that are not in `gradle/libs.versions.toml` unless the issue says so.
7. Style: Kotlin official code style, 4-space indent, no wildcard imports, KDoc on public
   types. Keep functions small. No commented-out code, no TODOs without an issue number.
8. **Never use the em dash character** (Unicode U+2014) anywhere: code, comments, docs,
   commit messages, PR text. Use a comma, colon, parentheses, or a plain hyphen. A hook on
   this machine rejects file writes that contain it.

## 4. Emulator

Run the app only when the issue's **Verify** section asks for it. The AVD `Pixel_8_API_36`
exists once issue #2 is closed (it is a dependency of every issue that needs it).
`adb` and `emulator` are not on PATH; use the full paths below.

Two emulator slots are shared by all agents, each taken in turns with its own lock
directory: slot 1 `/c/dev/.emulator-lock` (`emulator-5554`) and slot 2 `/c/dev/.emulator-lock-2`
(`emulator-5556`). `EMU_SLOTS` overrides the number (a third would be `.emulator-lock-3`,
`emulator-5558`), but three busy emulators overload this machine. `tools/emulator_slot.sh`
(Git Bash, run from your worktree root) takes whichever slot is free, boots its emulator if
needed, clears ANR dialogs, and prints `SLOT=<k> SERIAL=<serial>` as the last line of its output.
Use `<owner>` =
`issue-<number>` (no spaces). **Every `adb`, `installDebug` and `connectedDebugAndroidTest` call
must carry the serial** (`ANDROID_SERIAL=<serial>` or `adb -s <serial>`), because the other
slots belong to other agents. Never use the old snippet (one lock, no serial): it would run
tests on a slot someone else holds.

Your shell does not persist between Bash tool calls, so use one of these two patterns.

Pattern A, separate calls (preferred; works across tool calls and tool timeouts):

```bash
# call 1 (waits for a slot; run it with run_in_background if both slots may be busy, because
# the wait can take 90 minutes and a foreground Bash call times out after 10 minutes)
bash tools/emulator_slot.sh acquire issue-<number>      # last line: SLOT=2 SERIAL=emulator-5556
# calls 2..n: always pass the serial you were given
SERIAL=emulator-5556; ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb"
ANDROID_SERIAL=$SERIAL ./gradlew installDebug
"$ADB" -s $SERIAL shell am start -n dev.stackfall/dev.aitris.MainActivity
mkdir -p build/screenshots
"$ADB" -s $SERIAL exec-out screencap -p > build/screenshots/<name>.png   # then open the PNG
ANDROID_SERIAL=$SERIAL ./gradlew :app:connectedDebugAndroidTest
# last call, also after a failure
bash tools/emulator_slot.sh release 2 issue-<number>    # <slot> <owner>
```

Pattern B, everything in one Bash call (the trap releases the slot even when a step fails):

```bash
source tools/emulator_slot.sh acquire issue-<number> || { echo "no slot"; exit 1; }
trap 'bash tools/emulator_slot.sh release "$EMU_SLOT" issue-<number>' EXIT
./gradlew installDebug                  # ANDROID_SERIAL, EMU_SLOT and ADB are exported by `source`
"$ADB" shell am start -n dev.stackfall/dev.aitris.MainActivity
```

**Full run on both emulators:** `bash tools/full_run.sh` (`RUNS=2` for the two runs before a merge) builds
the two APKs once, takes both slots itself (do not hold one already) and runs half of the tests on each
with `am instrument` and `numShards`; with only one slot free it runs everything there. Start it with
`run_in_background`: it takes about 7.5 minutes on a quiet PC (one run, 439 s, 1 January 2027, 495 tests) and
longer while others build, against 17 on one emulator (with Gradle and animations), plus
any wait for a slot. It prints `full run <i> rc=<rc> testcases=<n> failures=<n> time=<t>` to
`build/full_run.log`, lists failed and skipped tests with their message, and fails if a test was skipped or
did not run exactly once. The app is reinstalled before each run. Within a run app data stays from test to
test, as with Gradle, but a half has other tests before a given one than a run on one emulator has.
This split run is the normal check before a merge. Run `connectedDebugAndroidTest` on one emulator as well
when a change touches saved data, listeners or other state that lives between tests, or when a failure appears
in only one of the two kinds of run. It does not replace the three runs of section 5.

`full_run.sh` runs the tests with `am instrument --no-window-animation`: the three animation scales of the
emulator are 0 during the run. Compose under a test rule does not read them, so its fades and the countdown
keep their times. `am` sets them back only if it lives to the end, so the script sets all three to 1 before it
releases the slots, also after Ctrl+C or a timeout. If the script itself was killed with `kill -9`, do that by
hand, holding the slot: `"$ADB" -s <serial> shell settings put global <name> 1` for `window_animation_scale`,
`transition_animation_scale` and `animator_duration_scale`.

Rules:
- Device tasks (`connected*`, `device*`, `install*`, `uninstall*`) refuse to run unless `ANDROID_SERIAL` is an `emulator-NNNN` serial, and reject `--serial` (a Gradle guard in `app/build.gradle.kts`), so the owner's phone is never touched. Never pass `-Paitris.allowDevice`; it is for the owner only.
- `acquire` is safe to repeat: the same owner gets the slot it already holds, so a short polling
  loop also works (`EMU_GIVE_UP_SECONDS=240 bash tools/emulator_slot.sh acquire ...`, repeat while
  the status is 3). Status 3 means no free slot in time (after 90 minutes by default: stop, say so
  in the PR, and report it); status 4 means the emulator did not boot in 10 minutes or adb could
  not list devices (the lock is already released). While waiting it
  prints each busy slot's owner line once a minute.
- `release` only removes the lock if its owner file names your owner. Release right after your last
  emulator step, even when a step failed. The emulator keeps running for the next agent (booting
  costs minutes); the owner shuts the emulators down.
- Stale locks: if a lock's owner file (`cat /c/dev/.emulator-lock*/owner`) is older than 2 hours,
  report it to the orchestrator in your reply. Never remove another agent's lock yourself. The
  script never breaks locks automatically. A lock dir with no `owner` file means the agent died
  between `mkdir` and writing the owner: judge it by the directory's modification time, with the
  same 2-hour rule (report, never break).
- Owner names must be unique per running agent (`issue-<n>`, `review-<pr>`). Two live agents with
  the same owner silently share a slot.
- A connected result XML with zero `<testcase` elements is a failed run, not a pass. Count them with
  `grep -c "<testcase" "<xml>"` per file (quote the path: the device folder name contains spaces and
  parentheses), or the total for a run with
  `find app/build/outputs/androidTest-results/connected -name '*.xml' -exec cat {} + | grep -c "<testcase"`.
  Do not trust the `tests` attribute of `<testsuite>`: a reviewer saw it say tests="1" in a file that
  held 45 `<testcase>` elements. Zero testcases means redo the run.
- Never judge a connected run by Gradle's exit code alone: on 27 December 2026 Gradle itself printed
  `BUILD SUCCESSFUL` (exit 0) for two runs whose XML held a single failed `testRunFailed` testcase
  ("Process crashed"). Read the result XML: testcase count and failures.
- When a run stalls or a test times out, first look for an "Application Not Responding" dialog:
  `"$ADB" -s <serial> shell dumpsys window | grep mCurrentFocus`. A result from a run blocked by one
  counts neither as a pass nor as a caught mutant. `acquire` hides and dismisses these dialogs; act
  on its `WARNING` lines.
- "Process crashed" with a SIGABRT in ART's `Signal Catcher` thread (`Runtime::DumpForSigQuit`) is
  an infrastructure failure: the overloaded host caused an ANR and ART aborted while dumping it.
  Confirm with `"$ADB" -s <serial> logcat -b crash -d` (no `dev.aitris` code frame on the
  stack), then treat it like the next bullet.
- "Instrumentation run failed ... Expected N tests, received M" (or "status -1") is an
  infrastructure failure. Rerun once on the same slot and report both results in the PR. Twice in a
  row is a finding.
- `acquire` also repairs a missing display cutout (Pixel 8 AVD, top inset 0); if it
  prints a `WARNING` about the cutout, do not trust a `GameGesturesTest` result from that slot.
- Never start an emulator yourself, and never `emu kill` without holding that exact slot. If the
  emulator of the slot you hold is wedged (adb shows `offline` for over a minute), you may
  `"$ADB" -s <serial> emu kill` it, then `release` and `acquire` again (the script boots whatever
  emulator is missing).
- After `acquire` ends with status 4 you hold no slot (the lock is released, and `ADB` is not
  exported), so do not kill anything yet. If its message says the emulator did not finish booting,
  take the slot again with `EMU_SKIP_BOOT=1` (the message prints the command) and check that the
  `SLOT=` line names the same slot. Only then `emu kill` that serial, `release` and `acquire` again.
  If it names another slot, `release` it and report.
- Slot 2 (and a slot 3) uses its own AVD, `Pixel_8_API_36_b` (`..._c`), which the script
  creates on first use by copying the `config.ini` of `Pixel_8_API_36` (avdmanager is not
  installed; one writable AVD cannot run twice). The copy is never refreshed: after changing the
  base AVD, delete `~/.android/avd/Pixel_8_API_36_b.*` and `..._c.*`. The first boot of a new AVD
  is slower (data partition is built, about 3 minutes).
- When an issue says `adb ...`, it means `"$ADB" -s <serial> ...` as above.
- Screenshots go in `build/screenshots/` (gitignored). Never commit them. Describe what you saw
  in the PR body.
- Instrumented tests: `ANDROID_SERIAL=<serial> ./gradlew :app:connectedDebugAndroidTest` (while holding
  that slot; without the serial the Gradle guard refuses to run).
- If the emulator will not start (for example the AVD is missing), say so in the PR and stop
  short of claiming the UI was checked.
- A cold boot takes about 2 to 3 minutes (rendering is in software). After `am start`, wait about
  10 seconds before the screenshot, or you will capture the system splash screen.
- Use Git Bash for these commands: in PowerShell, `>` re-encodes the PNG and corrupts it.

## 5. Before you open a pull request

Run the issue's **Verify** commands and make sure they pass. At minimum:

- Engine-only issues: `./gradlew :engine:test`
- Anything touching `:app` or the build: `./gradlew test lint assembleDebug assembleDebugAndroidTest assembleRelease` (the standard check: `assembleDebugAndroidTest` compiles the instrumented tests, which the others skip, and `assembleRelease` builds the APK for the phone)

If you added or changed instrumented tests, run `./gradlew :app:connectedDebugAndroidTest --rerun-tasks`
3 times in a row (one lock hold) and report all three results. One green run proves nothing about
flakiness, and a reviewer will repeat it.

Then go through the issue's **Done when** checklist and confirm every item.

Known lint warnings you can ignore (report the count, do not fix): `OldTargetApi` (target SDK 36
is deliberate), `DataExtractionRules` (backup rules, open in #227). Any lint **error**, or a
new warning your change introduced, must be fixed or explained in the PR.

## 6. Commit and pull request

- Commits with imperative messages that end with the issue number, for example
  `Add Board text fixtures (#6)`. One commit per issue is fine when the pieces only compile together.
- Push the branch (`git push -u origin <branch>`) and open a PR against main:
  `gh pr create --repo DavidZ3/aitris --base main --title "<issue title> (#<number>)" --body "<body>"`.
  The body starts with `Closes #<number>`, then a short summary, the verification you ran with
  results, and anything you skipped or were unsure about.
  Always push with the explicit `origin <branch>` form: a worktree created from `origin/main`
  tracks main, so a bare `git push` would aim at the wrong branch.
- If the issue asks you to watch CI, the run takes 20 to 60 seconds to appear after the PR is
  opened. Wait, then use `gh run list --repo DavidZ3/aitris --branch <branch>` and
  `gh run watch <id> --repo DavidZ3/aitris`. Never merge, even when CI is green.
- Do not merge the PR yourself. Do not push to main directly. Do not push tags.
- If a step failed or you skipped something, say so plainly in the PR body.

## 7. Review rounds

Every PR is reviewed by a separate reviewer agent following [REVIEWING.md](REVIEWING.md). Your
tests are reviewed as strictly as your code, including a "which plausible bugs would these
tests miss" pass, so write tests that would fail for a wrong implementation.

When you are asked to address a review:

1. Read every review comment: `gh api repos/DavidZ3/aitris/issues/<pr>/comments --jq '.[].body'`.
2. Work in the PR's existing worktree (or recreate it from the PR branch:
   `git worktree add ../stackfall-issue-<n> origin/<branch>` then `git checkout -B <branch> origin/<branch>`).
3. For each finding: fix it, or, if you believe it is wrong, explain why with a reference to the
   spec or issue. Do not silently skip any finding.
4. Run the Verify commands again. Commit (`Address review round <n> (#<issue>)`) and push to
   the same branch with `git push origin <branch>`.
5. Post one reply comment listing every finding by number with `fixed in <commit>` or
   `disputed: <reason>`:
   `gh api repos/DavidZ3/aitris/issues/<pr>/comments -F body=@reply.md`.

## 8. Checkpoints

Work can stop at any moment (usage limits, a restart), so checkpoint as you go:

1. At every milestone, commit and push work in progress to your own branch
   (`git push origin <branch>`). Do not wait for the end.
2. Keep `build/HANDOFF.md` in your worktree current (gitignored, because `build/` is). It holds
   what is done, the next step, the exact commands, and open questions.
3. After a restart, read `build/HANDOFF.md` and run `git status` before doing anything else.
4. Leave nothing of your own running, but never run `./gradlew --stop`: it stops the Gradle daemons
   of every agent on this machine and fails their builds. Idle daemons end by themselves.
