# 0023. A newer finger takes over when it acts, not when it lands

Status: Accepted

References: APP.md sections 3 and 8, ADR 0006 (replaces its "first pointer only"), ADR 0022, issue #242.

## Context

Only the first finger was followed, from its down until every finger was up. A second thumb that went down
before the first one lifted lost its whole swipe, tap, flick or hold, whichever of the two lifted first, and a
resting finger blocked every other one. In quick play touches overlap by a few hundredths of a second, so to the
player the game did not react.

## Decision

Every finger has a gesture of its own, with the rules it has alone. Then:

1. **The first step, drop or hold of a finger ends the gestures of all fingers that went down before it.** What
   they do afterwards is ignored until they are lifted, and a slow drop they were in is released first.
2. **A tap ends nothing.** One thumb can turn the piece while the other one slides or drops it.
3. **Fingers that go down less than 40 ms apart are one touch:** the first of them that does anything, also a
   tap, ends the others.

Until a finger does something it changes nothing for the others. So a palm that rests, before or during a swipe,
neither blocks nor stops it, and a gesture that is lifted before the next one acts counts in full.

A finger that is lost without a lift is cancelled: it does not turn or drop the piece, and a slow drop it was in is
released. That is so when the system cancels the touch, when a finger is missing from an event, and from Android 13
on when the system takes back one finger of several as a palm (`MotionEvent.FLAG_CANCELED` on its up, which Compose
reports as a lift).

ADR 0022 holds for each finger on its own: `DropGuard` knows which fingers went down after the latest lock or
have moved the new piece. A second finger does not make an old one new.

The rule is in `input/FingerGestures.kt`, plain Kotlin, with one unchanged `GestureController` for each finger.
`GestureModifier.kt` only feeds it. Nothing runs between touch events.

## Simulation

Synthetic swipes, 4000 per row. The four columns in the middle count **inputs**: per cent of the pairs where both
gestures give all that each gives alone. The last column counts what the **game** does with them: per cent of the
pairs where, besides that, `DropGuard` lets every hard drop through (ADR 0022).

| Overlap, first and second gesture | First finger only (before) | Newer finger takes over at its down | All fingers count | Decision | Decision, in the game |
|---|---|---|---|---|---|
| 20 to 60 ms, any and any | 0 | 37 | 100 | 96 | 92 |
| 20 to 60 ms, flick down and any | 0 | 0 | 100 | 87 | 71 |
| 20 to 60 ms, flick down twice | 0 | 0 | 100 | 79 | 0 |
| 20 to 60 ms, tap and any | 0 | 0 | 100 | 93 | 93 |
| 60 to 100 ms, any and any | 0 | 8 | 100 | 78 | 77 |
| 100 to 150 ms, any and any | 0 | 0 | 100 | 61 | 61 |

Of two flicks that overlap the game takes one hard drop, never two: the second finger was down when the first
piece locked.

The inputs of the second gesture were whole in every row but the first column. Other cases:

| Case | First finger only | At its down | All count | Decision |
|---|---|---|---|---|
| A resting finger, then a gesture: the gesture is whole | 0 | 100 | 100 | 100 |
| A palm lands and rests during a gesture: the gesture is whole | 100 | 22 | 100 | 100 |
| A tap during a long drag: both are whole | 0 | 0 | 100 | 100 |
| Two fingers make the same swipe, tap, flick or hold at once: it counts once | 100 | 100 | 0 | 100 |

## Alternatives considered

- **The newer finger takes over when it goes down.** The smallest rule, and what the issue proposed. It only
  moves the loss to the other thumb: a flick, and a tap, act at the lift, so each one that overlaps is lost. And
  a palm that brushes the screen stops the running swipe, which worked before.
- **All fingers count, always.** Nothing is lost, but a swipe with two fingers counts twice. And a flick that is
  lifted after the other thumb has already moved or dropped the piece slams it down where it was not aimed.
- **A tap ends the older fingers too.** One rule less, but a tap to turn the piece would stop the slide of the
  other thumb (in 94% of the long drags).
- **After a hard drop of another finger, a finger that was down may hard drop the next piece.** Rule 2 of ADR 0022 is
  there for a finger that is late for the old piece, and a thumb that flicks after the other one's hard drop is not.
  In the simulation both pieces then drop in 79, 21 and 18% of the pairs of flicks in turns (overlap of 20 to 60,
  60 to 100 and 100 to 150 ms) instead of 0. But one flick made with two fingers looks the same when they land
  40 ms or more apart: it drops two pieces in 8% of the cases at 40 to 60 ms and in 38% at 60 to 80 ms, instead of 0.
  An accidental slam cannot be taken back, a flick can be repeated.

## Consequences

- With long overlaps the older finger can still lose its end: a flick that is not lifted before the other thumb
  steps or drops stays a slow drop. A missed hard drop costs a swipe, a wrong one a piece.
- A finger that stays down after another one took over has to be lifted before it counts again.
- A second finger can now do what a first one could: a palm that touches for less than 250 ms turns the piece,
  and one that slides moves it. Before, this needed an empty screen. If Android takes the palm back, that comes only
  when it goes up: it prevents the turn, the hard drop and the rest of a slow drop. Steps that a sliding palm has
  already made stay, and so does the end of a swipe of the thumb that they ended.
- Two flicks that overlap: the first hard drops, the second was down at that lock, so it slow drops the next
  piece but does not hard drop it (ADR 0022, rule 2).
- 40 ms (`FingerGestures.TOGETHER_MS`) is a guess, to be tuned on the phone.
