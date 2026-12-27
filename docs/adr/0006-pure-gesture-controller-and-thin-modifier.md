# 0006. Gesture recognition as a pure `GestureController` plus a thin modifier

Status: Accepted

References: PLAN.md "Risks", APP.md section 8, issues #28, #55, #81, #139, #156, #157, #174.

## Context

Telling a tap from a drag from a flick decides how the game feels, and the thresholds will be tuned.
Compose's pointer APIs are coroutine based and need a device to exercise.

## Decision

- `input/GestureController.kt` is plain Kotlin with no Android imports: `onDown`, `onMove`, `onUp`,
  `onCancel` take pixel coordinates and millisecond times and return `List<Input>`. Thresholds are
  dp constants converted with the density passed in (step distances are multiples of the cell width).
  It holds per-gesture state (start point, whether the slop was left, axis, anchor for column steps, soft-drop start time,
  whether Hold already fired, the peak speed and the last 40 ms or so of samples).
- `input/GestureModifier.kt` provides `Modifier.gameGestures(cellWidthPx, onInput)`: `pointerInput`
  plus `awaitEachGesture`, one fresh controller per gesture, first pointer only, uptime as the clock,
  and `onCancel()` in a `finally` so a held soft drop is always released. Batched `historical` points are
  fed to `onMove` (oldest first) before each current point. A cancelled touch ends the gesture at once.

## Recognition rules (#156)

The first playtest on a high-density phone found swipes unresponsive: the flick speed was too high,
the speed was a mean that a rest or a slow-down diluted, and hold needed a speed for no reason.

- **Distance for hold.** Hold fires during the move at a fixed upward distance. Nothing else uses an
  upward swipe, so no speed test is needed.
- **Time held separates slow from hard drop.** The owner defines a slow drop as "swipe and hold", so
  a soft drop held for 200 ms is committed and its lift never hard-drops.
- **Peak speed only filters out slow drags.** A hard drop also needs 28 dp and a peak of 300 dp/s
  over any stretch of at least 40 ms of the gesture. A relaxed thumb has already slowed down by the
  time it lifts, so the peak is judged, not the speed at the lift. The accepted cost: a swipe with a
  pause of about 0.1 s before the lift may hard-drop.
- **Touch slop 10 dp,** so that a tap which drifts a little still rotates.
- **Short first step, hysteresis.** The first column step is shorter than the later ones, and the
  anchor moves by exactly one step, so reversing takes a full step.

## Deciding the axis (#174)

The axis used to lock at the 10 dp slop. A thumb sweeping sideways moves in an arc that often starts
steeply upward, so a sideways swipe locked vertical and held the piece, or did nothing.

- **Decide late.** The axis is decided only when an action is due: a column step, a hold or a soft
  drop. Leaving the slop circle only ends the tap.
- **Prefer sideways.** Sideways wins when it is at least 0.6 of the rise, or 0.75 of the dip. A
  wrong hold costs more than a repeated swipe. The accepted trade-off: a hold swipe slanted more
  than about 31 degrees from vertical moves the piece instead.
- **A silence counts as stillness.** With no events during a rest, a very short flick after it was
  measured from the touch-down and did not hard-drop. The old position now counts as held until
  40 ms before the next point. The accepted cost: a single report that jumps 12 dp or more after a
  silence reads as a flick.
- **A sideways end is not a hard drop.** At the lift, `HardDrop` also needs
  `|x - startX| < 0.75 * (y - startY)`. A sideways swipe starting 60 to 75 degrees below horizontal
  locks vertical, and without this it hard-dropped more often than not. An unwanted hard drop costs
  a piece, a missed one a repeated swipe.

Two further costs, to be judged in playtests. A vertical swipe that starts 30 to 50 degrees off
vertical and then straightens moves the piece far more often than under the old lock. And the
silence rule assumes a moving finger reports at least every 40 ms: with sparser reports a slow drag
could hard-drop.

Simulation of curved, minimum-jerk swipes (4000 per column, cell 34 dp), from issue #174:

| Rule | Sideways: hold | Steep sideways: moved / hold / nothing | Sideways arcing down: soft drop | Hold swipe: hold | Slanted hold (about 22 degrees): hold |
|---|---|---|---|---|---|
| Lock at the slop (rejected) | 9% | 49 / 47 / 4% | 10% | 100% | 100% |
| Ratio 1.0 up (rejected) | 6% | 70 / 29 / 0% | 3% | 100% | 100% |
| Ratio 0.75 up (rejected) | 2% | 93 / 7 / 0% | 3% | 100% | 99% |
| **Ratio 0.6 up** | 1% | 98 / 2 / 0% | 3% | 99% | 91% |
| Ratio 0.5 up (rejected) | 0% | 99 / 1 / 0% | 3% | 97% | 76% |

All rows but the first use 0.75 for downward swipes.

## Slide, then drop (#157)

A sideways drag may turn down into a drop without lifting. The **pivot** is the point of the latest
column step, and everything vertical (soft drop, hard drop distance, the sideways-end guard, peak
speed, the rest rule) is measured from it. The switch needs 20 dp down and twice as far down as
sideways, happens at most once, and never goes back, so a slow drop cannot slide the piece.

- **Down only (chosen).** A sideways gesture never becomes a hold.
- **Switch up to hold as well (rejected).** Holding ignores the piece's column, so sliding first
  gains nothing, and curved sideways swipes holding by mistake is the problem #174 fixed.

**No hard drop after a steep step.** The finger often sits part of a cell past the pivot at the
corner, so a slightly slanted flick completes one more step and, without a guard, hard drops one
column off (19 to 27% of flicks slanted 15 to 30 degrees). So a second or later step fired while the
last 10 dp of travel headed more than 45 degrees downward forbids the hard drop; the soft drop still
happens. No step is ever withheld.

Synthetic slide-and-flick traces, slides of 1 to 5 columns (success / hard drop in the wrong column,
per cent):

| Flick | Without the guard | With it |
|---|---|---|
| Rounded corner, or a rest at it | 100 / 0 | 99 to 100 / 0 |
| Slant 0 to 15 degrees | 92 to 95 / 2 to 3 | 92 to 95 / 0 |
| Slant 15 to 30 degrees | 54 to 58 / 20 to 24 | 54 to 58 / 0 to 0.1 |
| Very round corner (accepted residual) | 77 to 95 / 0 to 5.5 (1 column) | 49 to 95 / 0 to 5.5 (1 column) |
| Very round corner, slant 15 to 30 (accepted residual) | 18 to 42 / 26 to 40 | 14 to 42 / 11 to 24 |

The two residuals: a very round one-column swipe never fires a step, so it is a slightly slanted
straight drop (the same before #157); and on very round slanted swipes the finger itself mostly ends
in the other column (wrong against both intent and finger: 2 to 6%). Success of about 55% on 15 to
30 degree slants is to be judged in the owner's playtest.

Rejected:

- **Withhold the steep step (direction gate).** Higher success on slants, but it loses sideways
  steps on long drags with thumb drift (about 3% of them).
- **No hard drop while a full step is pending at the lift.** Alone it leaves 17 to 19% wrong on
  slants; added to the guard it only lowers success.
- **Flag by how far the finger came down between steps.** A drifting slide followed by a flick
  then hardly ever hard drops.
- **Other windows (6, 16 dp) and angles (30, 55 degrees), or a switch ratio of 1.5 to 1.73.** None
  brings very round slants under 2% wrong, and the ratios cost steps or cause holds on long drags.

## Alternatives considered

- **Compose's built-in detectors (`detectDragGestures`, `detectTapGestures`, `VelocityTracker`).**
  Less code, but they compete for the same pointer stream, their thresholds are not ours, and the
  combination (axis lock, column stepping, flick on release) still needs custom logic.
- **Recognition inside the engine.** Keeps "feel" in one place, but the engine would learn about
  pixels and density, which are UI concerns.
- **Android `GestureDetector`.** View-based, and not unit-testable without Robolectric.
- **A pure distance rule for hard drop (no speed).** Simplest and most sensitive, but a slow drop
  that travels far would hard-drop on the lift.
- **Speed as the mean over the last 100 ms.** The previous rule. A rest before the swipe, or a
  slow-down before the lift, lowered it, so the same swipe worked one time and not the next.
- **Speed at the lift** (the first version of #156: at least 500 dp/s, taken from samples in the last
  120 ms, commit time 300 ms). In simulation it hard-dropped only 17% of relaxed swipes that end at
  rest and 41% of relaxed swipes that lift while moving. Peak speed with 300 dp/s and 200 ms gives
  98% and 93%, with 0.1% false hard drops on slow drags and none after a hold of 200 ms or more (57%
  after a 100 ms pause). The figures come from synthetic traces, good for comparing rules; the
  owner's playtest decides.
- **A user setting for sensitivity.** Moves the tuning work to the player and needs settings wiring
  that does not exist yet; fix the defaults first.

## Consequences

- `GestureControllerTest` covers the thresholds with synthetic touch sequences on the JVM (the
  largest app test file); the modifier is covered on the emulator (`GameGesturesModifierTest`,
  `GameGesturesTest`).
- The controller needs measured sizes, so the modifier ignores gestures until `cellWidthPx >= 1`
  and the area is at least 10 px wide (#81 fixed a hang on zero width).
- The modifier restarts when `cellWidthPx` changes (`pointerInput(cellWidthPx)`), cancelling a
  gesture in progress.
- Thresholds are compile-time constants; making them settings would need a constructor change.
