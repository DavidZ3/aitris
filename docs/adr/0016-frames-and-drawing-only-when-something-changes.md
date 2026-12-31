# 0016. Frames only while PLAYING, drawing only when the picture changes

Status: Accepted

References: APP.md sections 3 and 4, #141, #217, #114, #49. Refines ADRs 0002, 0003 and 0004.

## Context

The owner wants no unnecessary work on the phone, to save battery. Swipe feel comes first, though: an input must
not wait longer than before. Until #141 and #217, `GameScreen` recomposed in every frame, the well was redrawn
in every frame because `elapsedMs` changed, and the frame loop also ran while the game was paused or over.
The Galaxy S24+ shows up to 120 frames a second.

## Decision

- **Asking for frames.** `GameViewModel.runFrameLoop` watches whether the status is PLAYING and calls
  `withFrameNanos` only then. The first frame after a stop adds no time, but applies queued inputs with `tick(0)`.
- **While PLAYING, one tick per display frame,** as before. An input is applied on the next frame.
- **Reading.** No composable reads the whole snapshot while composing, except the game over screen, which gets
  the last one. Each reader derives its part with `derivedStateOf`: the status for `GameScreen`,
  `TopBarState` for the top bar, `WellState` (board, piece, ghost) in the draw lambda of `Playfield`, and the text
  of the time for `TimeNumber` in a Sprint.
- **The running time shows tenths** (`hudTimeText`), so it is drawn at most ten times a second. The result and the
  table keep hundredths.
- **Animations keep their own clock and an end.** The line flash is aged on the frame clock for 250 ms, whatever the
  game does. A PR that adds a per-frame loop or a timer says when it stops (REVIEWING.md section 2).

## Alternatives considered

- **Leave it.** No code. But the cost ran in every second of play
  and also under a paused game, and the Sprint timer would have added to it.
- **Tick at 60 a second, or every second display frame.** About half the ticks on a 120 Hz screen. An input then
  waits up to 16 ms and not 8 ms, against the owner's first priority.
- **Sleep until the next thing can happen** (the engine says when the next row, lock or repeat is due, and a
  touch wakes the loop). Almost no work between two rows at level 1. But the engine needs a second way to say when
  things happen, which must agree with the 1 ms steps for ever, and at high levels there is nothing left to
  sleep. Worth another look only if a measurement on the phone shows that the empty ticks matter.
- **Take `elapsedMs` out of the snapshot.** Then equal snapshots would be dropped by the `StateFlow` and nobody would
  need derived values. But saving, results and tests want one complete state (ADR 0003).
- **Draw the well into a cached layer and only move the piece.** Saves drawing blocks that did not change. The well
  now draws about once a second while a piece falls at level 1, so there is little left to save.

## Consequences

- On the emulator, 10 s of play without a touch went from 528 and 600 drawn frames to 10, and paused or game over
  from 330 to 510 ms of CPU time to at most 10 ms (PR #220, #141 and #217 together, loaded host). That says nothing
  about battery life. **The phone has not been measured.**
- While PLAYING, every frame still runs a tick, builds a snapshot and works out the derived values, also when
  nothing is drawn. Whether these frames keep the display at its high rate is not known.
- A new value on the screen has to be put into the right derived state, or read in the smallest composable that
  shows it. `GameScreenRecompositionTest` and `PlayfieldRedrawTest` catch a wrong choice, on the emulator only.
- Something new that the well draws has to be in `WellState`, or its change is not seen.
- Nothing may rely on a new snapshot to move forward in time. A frozen line flash was the result once (#114).
