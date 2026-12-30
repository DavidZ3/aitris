# 0012. Gestures only and portrait only (personal build)

Status: Accepted

References: owner decision #27, PLAN.md "Controls" and M5.

Implementation: complete (#187 removed `GameSettings.theme`). #117 removed the button row
and the control-scheme setting, locked portrait and hid the system bars.

## Context

The game is for one person on one phone (Galaxy S24+, about 384 dp wide). Supporting several input
methods and orientations multiplies layouts, settings and tests.

## Decision

- Input is touch gestures only (ADR 0006): drag to move, tap to rotate (left third: counter-clockwise),
  swipe down and hold for a slow drop, quick swipe down to hard drop, swipe up to hold the piece. No on-screen buttons, no
  control-scheme setting, no keyboard or controller support (#52 dropped).
- The layout is portrait only (APP.md section 6), one dark palette (`DuskPalette`), no light theme
  (#40 dropped) and no accessibility pass (#43 dropped).
- The status and navigation bars are hidden while the game screen is shown, and come back on every
  other screen (`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`; `HideSystemBars.kt`, #117). The board nearly
  reaches the screen edges, where a sideways drag triggered Android's back gesture and left the game.
  While the game is `PLAYING` the gesture area also keeps `systemGestureExclusion()` (`GameScreen.kt`),
  which covers a second swipe made while the bars are showing (APP.md section 6). Under the pause and
  game over overlays nothing is excluded, so the back swipe works there.

## Alternatives considered

- **Buttons as an option** (they existed: `ControlButtons.kt`, #25). Discoverable and precise, but
  the 72 dp button row takes height from the board and doubles the input paths to test.
- **Landscape and tablet layouts.** Needed for a store release, not for one phone.
- **Hardware keyboard and controller.** Cheap with Compose key events, but nobody plays that way.
- **`systemGestureExclusion()` alone, with the bars visible.** Keeps the clock and battery in view, but
  Android honoured the exclusion only for about the lowest 187 dp, so edge drags higher up still left
  the game (measured on PR #170). With hidden bars all 12 test drags moved the piece.

## Consequences

- The board can take almost the full width (APP.md section 6).
- Fewer settings and tests; `GameSettings.controlScheme` (#117), `theme`, `dasMs` and `arrMs` (#187) are gone.
- The game is not accessible to players who cannot use gestures; accepted for a personal build.
- Portrait is enforced in the manifest (`android:screenOrientation="portrait"`). Lint warns about that, so
  the activity suppresses the two checks.
- With the system bars hidden, the clock, battery and notifications are not visible during play, and
  Android shows a "Viewing full screen" notice once.
- Two quick swipes from the very screen edge still count as a Back press. That pauses a running game,
  and a second Back leaves it.
- The bars must be hidden again after returning from Home or screen off, and after a dialog took focus.
