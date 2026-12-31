# 0022. A drop belongs to one piece

Status: Accepted

References: ENGINE.md 14.3 and 14.4, APP.md sections 3 and 8, ADR 0006, issue #232, UX review of 1 January 2027 (D1, D2).

## Context

Two kinds of drop reached a piece they were not meant for. A slow drop with the finger kept down ran
on into the next pieces: one touch placed four. And a flick at the moment a piece locked by itself
slammed the next one down before it could be steered. A drop cannot be taken back, so the wrong piece
is lost. But a swipe that is ignored is just as annoying, and a fast player flicks piece after piece.
So a slow drop is left out only when it was clearly meant for a piece that has locked, a hard drop already
when in doubt.

## Decision

1. **A slow drop ends when its piece locks,** and one touch starts at most one slow drop.
2. **A finger that was already down when a piece locked does not hard drop the next piece.**
3. **For 200 ms after a piece has locked by itself,** no finger hard drops, and a finger that was already
   down does not start a slow drop. One ignored hard drop ends the 200 ms, and so does a pause.
4. **A finger that has moved the new piece sideways counts as a new one.**

Everything else counts, at once. Also a flick straight after a hard drop, and every step, rotation and hold.

So, for a piece that locks by itself:

| The finger | Slow drop of the next piece | Hard drop of the next piece |
|---|---|---|
| was in a slow drop at the lock | after a lift | after a lift, then as in the last row |
| was down, resting or sliding, pulls within 200 ms | after a lift | after a lift, then as in the last row |
| was down, resting or sliding, pulls later | at once, until the lift | after a lift |
| was down, moved the new piece, then pulls | at once | from 200 ms on |
| goes down after the lock | at once | from 200 ms on, or as the second flick |

Why rule 2 has no time limit: a finger that waits to drop the new piece and one that is late for the old
piece look the same. A slow drop can be seen and stopped, a hard drop cannot. So the flick of such a finger
slow drops the piece until the lift, and nothing more. The next touch is a new one and is not held back.

"Moved" means a step that happened (a `Moved` event). A push against a wall or a block shows nothing.
Rotation and hold need no rule: a tap and an upward swipe end their gesture, so no drop follows them.

## Where it lives

- **The engine ends soft drop at the lock** (`Game.lockActive`). It has to hold from the lock on, and a
  tick can go on for up to 100 ms after it. A `SoftDropReleased` without a held soft drop does nothing:
  it used to reset the gravity of the next piece when the finger was lifted later.
- **`game/DropGuard.kt` leaves out the drops,** asked by `GameViewModel`. It is plain Kotlin. The gesture
  modifier tells the ViewModel when a finger goes down. `GestureController` is unchanged and knows no
  pieces.
- **The queue is applied one input at a time** (`Game.tick(0, one input)`, then the time of the frame),
  which gives the same game as one tick with all of it. The guard is asked when the turn of an input
  comes, so it knows whether a step before it in the same frame moved the piece.
- **A hard drop is known by the order of two events:** `HardDropped` right before `PieceLocked`. Every other lock
  counts as automatic. Whoever puts an event between the two breaks the rule for quick flicks.
- **One slow drop for each touch** is what `GestureController` gives already: it sends `SoftDropPressed` once,
  and no step after it. So the guard needs to know only whether the finger was down at the lock.
- **Time is `elapsedMs`,** the simulated time. The lock counts from the frame that shows it. Nothing runs
  for the guard: it compares two numbers when a drop comes.

## Simulation

Synthetic swipes of 50 to 110 dp, 4000 per row, with an automatic lock at a random moment while the
finger is down and every step possible. Per cent of the swipes that drop the next piece, slow / hard:

| Swipe | Duration | No rules | A finger from before the lock never drops unless it moved the piece | Decision |
|---|---|---|---|---|
| Sideways, starting 0 to 75 degrees below, levelling out (traces of #174) | 100 to 300 ms | 5.5 / 0 | 0 / 0 | 0 / 0 |
| | 300 to 600 ms | 5.5 / 0 | 0 / 0 | 0.2 / 0 |
| Sideways, end curving down to 60 to 90 degrees | 100 to 300 ms | 7.9 / 7.3 | 4.7 / 0.6 | 4.7 / 0.6 |
| | 300 to 600 ms | 9.0 / 3.7 | 5.3 / 1.8 | 5.3 / 1.8 |
| Down, starting 30 to 50 degrees off vertical | 100 to 300 ms | 48 / 70 | 11 / 0.3 | 11 / 0.3 |
| | 300 to 600 ms | 48 / 8.8 | 13 / 0.4 | 14 / 0.4 |
| Straight down | 100 to 300 ms | 39 / 99.6 | 0 / 0 | 0 / 0 |
| | 300 to 600 ms | 38 / 7.5 | 0 / 0 | 0.8 / 0 |
| Resting for 0 to 300 ms, then straight down | 100 to 300 ms | 64 / 99.7 | 0 / 0 | 12 / 0 |
| | 300 to 600 ms | 52 / 7.6 | 0 / 0 | 18 / 0 |

Ends that curve down to 60 degrees or less give 0 in every column. All hard drops that are left come from
swipes that moved the new piece first: the same swipe does the same on a piece that was in play all along.
The slow drops of the last group are pulls that began 200 ms or more after the lock.

A slow drop is left out too because every flick begins with one, and it is 20 times gravity: 60 ms of it
are 1 row at level 1, 3 at level 5, 8 at level 8 and 18, nearly the whole well, at level 10.

## Alternatives considered

- **A finger from before the lock never drops unless it moved the new piece** (the version before). It
  ignored a thumb that was laid down to be ready, however late it pulled.
- **Let such a finger hard drop too, once the 200 ms are over.** Then 12% of the flicks after a rest hard
  drop the next piece (100 to 300 ms, last group above), and any of them can be one that was only late for the old piece.
- **Start a pull that was too early once the 200 ms are over.** It would drop a piece the finger did not
  mean, only later.
- **Everything in the engine.** It would need a "touch began" input, which is not a rule of the game, and
  the guard would have to go into `SavedGame`.
- **Everything in the ViewModel.** It sees a lock only after the tick, up to 100 ms late, while the next
  piece already falls fast.
- **In `GestureController`.** Its traces would no longer depend on the touch alone (ADR 0006).
- **The 200 ms after every lock.** Simpler, but it would swallow the second of two quick hard drops.

## Consequences

- Fast play is unchanged. An automatic lock swallows at most one flick of the fingers that go down after it, and the
  flick of every finger that was down at it (with ADR 0023 that can be more than one).
- 200 ms (`DropGuard.GUARD_MS`) is a guess, to be tuned on the phone.
- An ignored flick of a finger that went down after the lock still soft drops while it is on its way. From
  about level 8 on this can take the next piece far down. It does not lock and can be steered. Accepted by
  the product owner.
- `onInput` stays a plain queue without the guard, for input that is not a touch. Only tests use it now.
