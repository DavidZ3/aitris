# AiTris: plan and strategy

AiTris is a falling-block puzzle game for Android: seven four-cell pieces drop
into a 10-wide well, the player moves and rotates them, and full rows clear.

## Identity and ground rules

The mechanics of the genre are fair game. The branding of the famous original is
not, and its owners actively enforce their trademark and trade dress, especially on
app stores. So:

- Name: **AiTris** (decided by the owner, 1 January 2027) for the app, the repository, the package `dev.aitris` and the code identifiers. The project was called Stackfall and Airis before; only the application id `dev.stackfall` and the DataStore name `"stackfall"` keep the old name, because the installed app and its data hang on them.
- Look: our own palette and block style, but the classic per-piece colors are used (owner decision: this is a personal build).
- Audio: our own generated sound effects; the music is a CC0 chiptune track (see docs/ASSETS.md), not a folk-tune theme.
- In code, the pieces are just `Piece` / `PieceType` (I, O, T, S, Z, J, L as shape names).

## Tech stack

| Concern | Choice | Why |
|---|---|---|
| Language | Kotlin | First-class on Android, great for a pure-logic core |
| UI | Jetpack Compose + `Canvas` | One toolkit for menus and the playfield; `Canvas` is plenty fast for a 10x20 grid |
| Game loop | Coroutine driven by `withFrameNanos` | Syncs to display vsync, stops automatically when the screen is not visible |
| State | `ViewModel` + `StateFlow` of immutable snapshots | Survives rotation; one-way data flow |
| Persistence | Jetpack DataStore | Settings and high scores |
| Audio | `SoundPool` for effects, `MediaPlayer` for the looping music | Low-latency short effects; one streamed music track |
| Build | Gradle Kotlin DSL + version catalog | Current Android standard |
| Tests | JUnit 5 / kotlin.test for the engine, Compose UI test for a smoke test | Engine logic is where the bugs live |
| SDK | minSdk 26, compile SDK 37.2 (required by the Compose libraries), target SDK 36 | Covers ~all active devices; meets Play target rules |

Local environment notes: Android Studio 2026.1 and the SDK are installed. The `java`
on PATH is Java 8, which is too old for Gradle builds; command-line builds use Android
Studio's bundled JDK 21 (`C:\Program Files\Android\Android Studio\jbr`) via `JAVA_HOME`.
The build downloads SDK platform 37.2 itself. The emulator `Pixel_8_API_36` is created by
hand in issue #2; a phone over USB/wireless `adb` also works.

## Architecture

Two Gradle modules, so the game rules never depend on Android:

```
aitris/
  engine/            pure Kotlin/JVM library, no Android imports
    Board            10 x 40 cell grid (20 visible, rest is spawn buffer)
    PieceType, Piece shapes, rotation states, position
    Rotation         rotation with wall-kick tables (I piece has its own table)
    Randomizer       7-bag shuffler with an injectable seed
    Gravity          level -> fall speed curve
    Scoring          line clears, drops, combos, back-to-back
    Game             state machine: tick(dtMs, input) -> GameSnapshot + events
  app/               Android application
    GameViewModel    owns Game, runs the frame loop, exposes StateFlow<GameSnapshot>
    ui/              GameScreen (Canvas), MenuScreen, PauseOverlay, GameOverScreen, Settings
    input/           touch gestures -> engine Input
    feedback/        haptics, sound effects and music react to engine events (LineClear, Lock, LevelUp, GameOver)
    data/            DataStore repositories for settings and scores
```

Key design decisions:

1. **Deterministic engine.** Time and randomness are inputs (`dtMs`, seed). The same
   seed plus the same input log always produces the same game. This makes the engine
   fully unit-testable and enables replays later.
2. **Engine owns timing rules.** Gravity, lock delay, and auto-repeat for held
   left/right (DAS/ARR) live in the engine as state driven by `tick`. The UI only
   reports "left pressed / released", which keeps feel consistent and testable.
3. **Events, not callbacks.** Each tick returns events (`Locked`, `LinesCleared(n)`,
   `LevelUp`, `GameOver`). Audio, haptics, and animations subscribe to those.
4. **Immutable snapshots for rendering.** The renderer draws whatever snapshot it is
   handed; it never mutates game state.
5. **Readable board fixtures in tests**, for example:
   ```
   ..........
   ....T.....
   ###TTT.###
   ```

## Gameplay spec (v1)

- 10 x 20 visible well, pieces spawn centered above it.
- 7-bag randomizer, 3-piece next queue, hold (once per piece), ghost piece.
- Rotation both directions with standard wall kicks so rotation feels modern.
- Soft drop, hard drop.
- Lock delay 500 ms, reset on move/rotate, capped at 15 resets per piece.
- Level up every 10 lines; gravity speeds up per level.
- Scoring: 100 / 300 / 500 / 800 x level for 1-4 lines, plus drop points, combo bonus,
  back-to-back bonus for consecutive 4-line clears.
- Game over when a new piece cannot spawn.
- Modes: Marathon (endless), Sprint and Zen (see Milestones). Pause and auto-pause when the app is backgrounded.

## Controls

Gestures only (owner decision, issue #27; there are no on-screen buttons and no control-scheme setting):

- Drag horizontally: the piece follows, stepping a little before the finger covers a full cell (#156).
- Tap: rotate clockwise (tap left third of the screen: counter-clockwise).
- Swipe down and hold: slow (soft) drop until the lift. Quick swipe down: hard drop.
- Swipe up: hold.
- Slide sideways, then drop without lifting (#157). The swipe sensitivity can be set to low, normal or high (#158).
- Haptic tick on lock and line clear (toggleable).

## How the work is organized

- **Specs:** [docs/ENGINE.md](docs/ENGINE.md) (game rules, exact APIs, reference values) and
  [docs/APP.md](docs/APP.md) (Android app architecture, rendering, palette, gestures,
  persistence). They are the source of truth; issues point into them by section number.
- **Issues:** every task is a GitHub issue written so a junior or automated implementor can do
  it without design decisions: exact files, signatures, behavior, tests with expected values,
  verify commands, and a "Done when" checklist. Each lists the issues it depends on.
- **Labels:** `agent-ready` (hand to an implementor agent once its dependencies are closed) and
  `human` (needs you: decisions, device playtests, accounts, secrets). Area labels (`engine`,
  `ui`, `input`, `audio`, `data`, `infra`, `release`, `stretch`) are informational.
- **Implementor workflow:** [AGENTS.md](AGENTS.md): branch per issue, tests, verify, PR with
  `Closes #n`, never merge their own PR.
- **Verified toolchain (2026-12-17):** Gradle 9.6.0, AGP 9.5.3, Kotlin 2.4.21, Compose BOM
  2026.12.00, compile SDK 37.2, target SDK 36, min SDK 26. A throwaway project built from issue
  #1's exact text passed `test lint assembleDebug` on this machine.

Engine work can fan out once the scaffold lands. Roughly, after #1: wave 1 = #7, #12, #13,
#17, #18; wave 2 = #6, #10, #16; wave 3 = #8, #14; wave 4 = #9, #11, #15; then #19, then #54.
App work is mostly sequential because most issues touch `GameScreen.kt`; M2 has a parallel
stretch (#21, #24, #25 after #20) and #28 can start as soon as the engine is done.

## Milestones

Each milestone ends with something you can run, and a commit.

Tasks are tracked as GitHub issues grouped into
[milestones](https://github.com/DavidZ3/aitris/milestones). The issues are the
source of truth for what is left; this table is the summary.

| # | Milestone | Done when |
|---|---|---|
| M0 | Scaffold | Gradle project with `:engine` and `:app`, blank Compose screen runs on emulator/phone, one engine test passes, GitHub Actions runs `test` + `assembleDebug` |
| M1 | Engine core (test-first) | Spawn, move, rotate with kicks, gravity, lock delay, line clear, bag, hold, scoring, game over: all covered by unit tests |
| M2 | Playable | Canvas renders well, active piece, ghost, next queue, hold, score; a full game is playable on a phone (the early on-screen buttons were removed later, see Controls) |
| M3 | Feel | Gesture controls, line-clear animation, haptics |
| M4 | Game shell | Main menu, pause/resume, game over screen, high scores, settings (haptics, sound, music, ghost on/off; no controls section) |
| M5 | Polish | Sound effects, music, app icon, splash; portrait only (no tablet or landscape layout), dark palette only (no light theme, no accessibility pass) |
| M6 | Release | Sideloaded release APK (not debuggable, ADR 0021) from the latest GitHub release (#122, #124, #125, #226, #237). No Play Store release, no private upload key and no R8 (dropped) |

Stretch goals after v1, all built: T-spin detection and scoring (#48), Sprint (#49, 40 lines, timed) and Zen
(#50) modes, statistics screen (#53). Dropped: replays, controller support (see Dropped below).

## Risks and how we handle them

- **Game feel** (input lag, sluggish rotation) is what makes or breaks this genre.
  Mitigation: engine-owned timing, frame-synced loop, test on a real
  phone early (end of M2).
- **Gesture ambiguity** (tap vs. drag vs. flick). Mitigation: explicit thresholds in
  one `GestureController`, unit-tested with synthetic touch sequences, plus a swipe sensitivity setting (#158).
- **Frame drops from Compose recomposition.** Mitigation: draw the well in a single
  `Canvas` reading the snapshot inside the draw phase, so only drawing reruns each frame.
- **Trademark trouble if it is ever published.** Mitigation: the identity rules above (this is a personal build, so the risk is low).

## Open questions

Tracked as `decision` issues:

- Decided: the game is named AiTris (decided by the owner, 1 January 2027, replacing #38).
- Decided: gestures only, no buttons ([#27](https://github.com/DavidZ3/aitris/issues/27)).
- Decided: personal sideload only ([#47](https://github.com/DavidZ3/aitris/issues/47) closed as not planned).

## Dropped (closed as not planned)

Owner decisions for a personal build. These are not coming back unless the owner reopens them:

- #40 Paper (light) theme and theme setting, #43 accessibility pass.
- #46 signed APKs on GitHub Releases, #56 upload keystore, #47 Play Store release, #96 R8 minified build check. Distribution is the sideloaded APK from the latest GitHub release (#125, shared debug key from #124, #237), since #226 the non-debuggable release build (ADR 0021).
- #51 replays, #52 keyboard and game controller support, #4 first-run checkpoint.
- #160 daily challenge, built and then removed on the owner's request (1 January 2027, #256). The `daily_scores` key stays on phones that have it; the app does not read, write or delete it.

The stretch roadmap that was kept, now built: #48 T-spins, #49 Sprint, #50 Zen, #53 lifetime statistics.

Added by the owner on 27 December 2026, all built: #156 responsive swipes (top priority), #157 slide then drop, #158 swipe sensitivity, #159 resume countdown.

Target device: a Samsung Galaxy S24+ (about 384 dp wide); development and tests run on the Pixel 8 emulator.
