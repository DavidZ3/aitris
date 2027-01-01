# 0006. Gesture recognition as a pure `GestureController` plus a thin modifier

Status: Accepted (that only the first pointer counts is superseded by [0023](0023-a-newer-finger-takes-over-when-it-acts.md))

References: PLAN.md "Risks", APP.md section 8, issues #28, #55, #81, #139, #156, #157, #158, #174, #184, #202, #242.

## Context

Telling a tap from a drag from a flick decides how the game feels, and the thresholds will be tuned.
Compose's pointer APIs are coroutine based and need a device to exercise.

## Decision

- `input/GestureController.kt` is plain Kotlin with no Android imports: `onDown`, `onMove`, `onUp`,
  `onCancel` take pixel coordinates and millisecond times and return `List<Input>`. Thresholds are
  dp constants converted with the density passed in (step distances are multiples of the cell width).
  It holds per-gesture state (start point, whether the slop was left, axis, anchor for column steps, soft-drop start time,
  whether Hold already fired, the peak speed and the last 40 ms or so of samples).
- `input/GestureModifier.kt` provides `Modifier.gameGestures`: a modifier node that feeds one fresh controller
  for each finger that goes down, with uptime as the clock, and cancels all of them in a `finally` so a held soft
  drop is always released. Which of several fingers counts is decided in `FingerGestures` (0023; before it, only
  the first pointer was followed). Batched `historical` points are
  fed to `onMove` (oldest first) before each current point. A cancelled touch ends the gesture at once.
  `cellWidthPx` is a lambda, read when a finger goes down, and a resize does not end a gesture (#202).
  Points are fed relative to where the area was on the screen at the down, so a layout that moves under
  a finger is not read as movement. That needs the layout coordinates, hence a node of its own.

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

The tables of this record come from probes that were not kept. `TouchSimulationTest` plays the same kinds
of movement and writes today's figures (#247).

## Slide, then drop (#157)

A sideways drag may turn down into a drop without lifting. The **pivot** is the point of the latest
column step, and everything vertical (soft drop, hold distance, hard drop distance, the
sideways-end guard, peak speed, the rest rule) is measured from it. So a slide that drifted upward
and then turns down never holds. Measured from the touch-down, it did (in review, up to 28% of
flicks after an arcing slide at a 34 dp cell). The switch needs 28 dp down and twice as far down as
sideways, happens at most once, and never goes back, so a slow drop cannot slide the piece.

- **Down only (chosen).** A sideways gesture never becomes a hold.
- **Switch up to hold as well (rejected).** Holding ignores the piece's column, so sliding first
  gains nothing, and curved sideways swipes holding by mistake is the problem #174 fixed.

**28 dp, so that a dip at a turn does not end the drag (#184).** A thumb may drop nearly straight
down where a drag turns round. Because the switch is one way, the correction that follows was then
lost and the piece soft dropped. The distance was 20 dp. Share of corrections lost by dip size, at a
35 dp cell, from the review of #157 (synthetic traces):

| Dip | 20 dp | 24 dp | 28 dp | 32 dp |
|---|---|---|---|---|
| 5 to 10 dp | 2% | 0.3% | 0% | 0% |
| 10 to 20 dp | 25% | 8% | 2% | 0.5% |
| 20 to 30 dp | 72% | 60% | 39% | 16% |

28 is the smallest step that keeps 10 to 20 dp dips at or under 5%. The author's probe has a
shallower dip (2 to 6% lost at 20 dp, under 1% at 24; for 20 to 30 dp about 70, 45, 15 and under 2%),
so it would have accepted 24. At a 34 dp cell every slide-and-flick row below stays within 1 point
of its 20 dp value. At a 23 dp cell the rows with a slanted flick lose up to 3 points of success,
with no more wrong-column drops. 32 dp is above the 28 dp a hard drop needs: it lost about 9 points
of success on short (30 to 50 dp) flicks. The costs of 28: a slow drop after a slide starts 8 dp
later, and a dip of 20 to 30 dp is still often taken as a drop. The 200 ms commit time counts from
that later start, so more of the medium-fast downward movements after a slide end in a hard drop
instead of a soft drop: 48 to 49% instead of 40% at a 35 dp cell, for movements of 250 to 450 ms
over 50 to 120 dp in the review of #184. Swipe and hold barely changes (under 1 point). To be judged
in the owner's playtest.

**No hard drop after a steep step.** The finger often sits part of a cell past the pivot at the
corner, so a slightly slanted flick completes one more step and, without a guard, hard drops one
column off (20 to 25% of flicks slanted 15 to 30 degrees). So a step fired while the last 10 dp of
travel headed more than 45 degrees downward forbids the hard drop; the soft drop still happens. No
step is ever withheld. The first step is included: a flick with no intended slide that starts off
vertical and straightens also steps, and it hard dropped in the shifted column (29 to 50% of flicks
starting 40 to 50 degrees off vertical, in review; at most about 2% with the guard).

Synthetic slide-and-flick traces, slides of 1 to 5 columns, cell 34 dp (success / hard drop in the
wrong column, per cent):

| Flick | Without the guard | With it |
|---|---|---|
| Rounded corner, or a rest at it | 100 / 0 | 99 to 100 / 0 |
| Slide drifting upward 0 to 40 degrees, then down | | 100 / 0, never a hold |
| Slant 0 to 15 degrees | 92 to 95 / 2 to 3 | 92 to 95 / 0 |
| Slant 15 to 30 degrees | 54 to 58 / 20 to 25 | 54 to 58 / 0 to 0.1 |
| Very round corner (accepted residual) | 77 to 95 / 0 to 5.5 (1 column) | 49 to 83 / 0 to 5.5 (1 column) |
| Very round corner, slant 15 to 30 (accepted residual) | 18 to 42 / 26 to 40 | 14 to 39 / 11 to 24 |

At a 23 dp cell the guarded figures are close: slant 15 to 30 gives 50 to 55 / 0 to 0.7, and very
round slanted corners 10 to 37 / 16 to 27.

Accepted residuals, to be judged in the owner's playtest:

1. A very round one-column swipe mostly fires no step before it heads down, so it is a slightly
   slanted straight drop (the same before #157).
2. On very round slanted swipes the finger itself mostly ends in the other column (wrong against
   both intent and finger: 2 to 6% at a 34 dp cell, 11 to 17% at 23 dp).
3. A plain flick that starts 50 to 70 degrees off vertical moves the piece one column and may then
   hard drop it there (17 to 51% in the review's probe, 2.5 to 24% in the author's). At that angle it
   cannot be told apart from a short slide followed by a drop.

Success of about 55% on 15 to 30 degree slants is also to be judged in the playtest.

Rejected:

- **Withhold the steep step (direction gate).** Higher success on slants, but it loses sideways
  steps on long drags with thumb drift (about 3% of them).
- **No hard drop while a full step is pending at the lift.** Alone it leaves 17 to 19% wrong on
  slants; added to the guard it only lowers success.
- **Flag by how far the finger came down between steps.** A drifting slide followed by a flick
  then hardly ever hard drops.
- **Other windows (6, 16 dp) and angles (30, 55 degrees), or a switch ratio of 1.5 to 1.73.** None
  brings very round slants under 2% wrong, and the ratios cost steps or cause holds on long drags.

## Sensitivity levels (#158)

Low multiplies all six distances and speeds of APP.md section 8 by 1.3. High multiplies the two
sideways step distances by 0.75 and leaves the other four alone. The other figures in this record
hold for Normal.

**Why High is not 0.75 of everything** (the issue's first table). Scaling hold, soft drop and flick
too made High fire on movements that were not meant: an upward twitch of 12 to 28 dp held in 18%
(Normal 0%), and a nudge of 22 to 40 dp hard dropped in 56% (Normal 20%). An accidental hold is the
owner's main complaint. The gain was small: every flick already hard drops and every upright hold of
45 dp or more already holds on Normal. What it gave up: a hold of 30 to 45 dp held in 100% instead
of 86%, and a drop held 100 ms hard dropped in 17% instead of 33%.

Synthetic traces, 4000 per cell, 34 dp cell, shares in per cent. The finger movements are the same
on all levels, except that intended slides are scaled with the step. "High, all" is the rejected
0.75 of all six.

| Movement: share of | Low | Normal | High | High, all |
|---|---|---|---|---|
| Sideways swipe, steep start: hold | 0 | 0 | 0 | 0.8 |
| Upright hold, 30 to 45 dp: hold | 22 | 86 | 86 | 100 |
| Hold starting 40 to 60 degrees up, ending upright: hold | 66 | 50 | 37 | |
| Upward twitch of 12 to 28 dp, not meant: hold | 0 | 0 | 0 | 18 |
| Flick of 30 to 45 dp: hard drop | 58 | 100 | 100 | 100 |
| Swipe, held 100 ms: hard drop (mistake) | 47 | 33 | 33 | 17 |
| Swipe, held 150 ms or more: hard drop (mistake) | 0 | 0 | 0 | 0 |
| Nudge of 22 to 40 dp in 150 to 350 ms: hard drop (mistake) | 3 | 20 | 20 | 56 |
| Nudge of 25 to 60 dp in 300 to 600 ms: hard drop (mistake) | 0 | 5 | 5 | 9 |
| Intended slide, aim off by 5 dp (standard deviation): wrong column | 0.1 | 1.6 | 5.8 | 5.8 |
| Tap drifting 10 to 14 dp: moves the piece | 0 | 6 | 88 | 88 |
| Flick starting 40 to 50 degrees off vertical: moves the piece | 33 | 55 | 72 | 72 |
| Slide then flick, 35 to 50 dp down: drop in the right column | 86 | 100 | 100 | 100 |
| Slide then flick, slanted 15 to 30 degrees: right / wrong column | 57 / 0 | 57 / 0 | 55 / 0.1 | 55 / 0.1 |
| Slide then flick, very round corner: right / wrong column | 65 / 0.7 | 61 / 1.2 | 55 / 2.7 | 55 / 2.7 |
| Slide then flick, very round corner, slanted 15 to 30 degrees: right / wrong column | 27 / 15 | 24 / 19 | 22 / 22 | 22 / 22 |

What short steps cost is left on High: more wrong columns, and a drifting tap moves the piece.

**The table is for 34 dp cells, and High is worse at smaller ones.** The owner's phone has cells of
about 35 dp. At 30 dp, Normal / High: an intended slide aimed 5 dp off lands in the wrong column in
2.7 / 9.5%, a drifting tap moves the piece in 40 / 100%, the slanted hold above holds in 44 / 32%, and
a very round corner drops in the wrong column in 1.7 / 3.5%.

**Open: the axis decision on High.** The axis is decided by whichever of the first step and the
action distance comes first. A first step of 0.3 cell against an unchanged hold distance therefore
wins more often, so a hold that starts slanted, or a flick that starts off vertical, moves the piece
more often than on Normal. Considered and not applied: deciding HORIZONTAL short of 0.4 cell only
when `sideways >= vertical`. In the simulation it gives Normal's figures for both rows (50 and 55%),
but it is not neutral on High: a very round corner drops in the wrong column in 3.2% instead of 2.7%.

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
- **A user setting for sensitivity** (first rejected, added by #158 when the owner asked for it;
  see below). It moved the tuning work to the player and needed settings wiring
  that did not exist yet, so the defaults were fixed first.

## Consequences

- `GestureControllerTest` covers the thresholds with synthetic touch sequences on the JVM (the
  largest app test file); the modifier is covered on the emulator (`GameGesturesModifierTest`,
  `GestureModifierTest`, `SecondThumbTest`, `LostFingerTest`), and its wiring in `GameGesturesTest`.
- The probes behind the tables of this record are not in the repository, so these tables cannot be run again as
  they stand. `TouchSimulationTest` writes today's figures for the same kinds of movement (#247).
- The controller needs measured sizes, so the modifier ignores gestures until `cellWidthPx >= 1`
  and the area is at least 10 px wide (#81 fixed a hang on zero width).
- A gesture ends at a lift, a cancelled touch, when another finger ends it (0023), or when the modifier is
  removed (pause, game over, leaving the screen). A new cell width or area width applies from the next gesture on, and a new
  place of the area is corrected for. None of them ends the running gesture.
- A change of screen density does not end a gesture either: it finishes with the old density.
- The thresholds are compile-time values. The sensitivity setting multiplies six of them
  (`GestureThresholds`), read when a gesture starts.
