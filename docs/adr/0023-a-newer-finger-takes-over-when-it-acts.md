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

ADR 0022 holds for each finger on its own: `DropGuard` knows which fingers went down after the latest lock or
have moved the new piece. A second finger does not make an old one new.

The rule is in `input/FingerGestures.kt`, plain Kotlin, with one unchanged `GestureController` for each finger.
`GestureModifier.kt` only feeds it. Nothing runs between touch events.

## Simulation

Synthetic swipes, 4000 per row, second gesture of any kind. Per cent of the pairs where both gestures give all
that each gives alone:

| Overlap, first gesture | First finger only (before) | Newer finger takes over at its down | All fingers count | Decision |
|---|---|---|---|---|
| 20 to 60 ms, any | 0 | 37 | 100 | 96 |
| 20 to 60 ms, flick down | 0 | 0 | 100 | 87 |
| 20 to 60 ms, tap | 0 | 0 | 100 | 93 |
| 60 to 100 ms, any | 0 | 8 | 100 | 78 |
| 100 to 150 ms, any | 0 | 0 | 100 | 61 |

The second gesture was whole in every row but the first column. Other cases:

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

## Consequences

- With long overlaps the older finger can still lose its end: a flick that is not lifted before the other thumb
  steps or drops stays a slow drop. A missed hard drop costs a swipe, a wrong one a piece.
- A finger that stays down after another one took over has to be lifted before it counts again.
- A second finger can now do what a first one could: a palm that touches for less than 250 ms turns the piece,
  and one that slides moves it. Before, this needed an empty screen.
- Two flicks that overlap: the first hard drops, the second was down at that lock, so it slow drops the next
  piece but does not hard drop it (ADR 0022, rule 2).
- 40 ms (`FingerGestures.TOGETHER_MS`) is a guess, to be tuned on the phone.
