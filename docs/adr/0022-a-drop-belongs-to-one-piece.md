# 0022. A drop belongs to one piece

Status: Accepted

References: ENGINE.md 14.3 and 14.4, APP.md sections 3 and 8, ADR 0006, issue #232, UX review of 1 January 2027 (D1, D2).

## Context

Two kinds of drop reached a piece they were not meant for. A slow drop with the finger kept down ran
on into the next pieces: one touch placed four. And a flick at the moment a piece locked by itself
slammed the next one down before it could be steered. A drop cannot be taken back, so the wrong piece
is lost. At the same time a fast player flicks piece after piece, and nothing may slow that down.

## Decision

Two places, by what each one knows.

- **The engine ends soft drop at the lock** (`Game.lockActive`). The rule is about pieces, not about
  fingers, and it has to hold from the lock on: a tick can go on for up to 100 ms after it. A
  `SoftDropReleased` without a held soft drop does nothing, because it used to reset the gravity of
  the next piece when the finger was lifted later.
- **`game/DropGuard.kt` decides which drops of a touch reach the game**, asked by `GameViewModel`. It is
  plain Kotlin and knows three things: the piece in play (a count of the locks), the piece the touch
  belongs to, and when the latest lock was if no hard drop caused it.
  - **A touch belongs to the piece it last moved sideways,** and until then to the one in play when it
    began. It drops no other piece, neither hard nor slowly.
  - For 200 ms after an automatic lock, a hard drop is ignored, whatever the touch belongs to.
- The gesture modifier reports `onTouchStart`. `GestureController` is unchanged: it knows no pieces, and
  every trace gives the same inputs as before.

**The clock is `elapsedMs`,** the simulated time of the game. It stands still in a pause. The time of a
lock is that of the frame that shows it, so the guard is up to one frame longer than 200 ms after the
simulated lock. Nothing runs for it: two numbers are compared when a drop comes.

**The queue is applied one input at a time** (`Game.tick(0, one input)`, then the time of the frame),
which gives the same game as one tick with all of it. The guard is asked when the turn of an input
comes, so it knows what happened before it in the same frame: a finger that went down behind a waiting
hard drop belongs to the next piece, and a step in front of a drop has moved the piece or not.

**Only a step that happened counts** (a `Moved` event). A slide that goes on over a lock and then turns
down is "slide, then drop" (#157) for the new piece, and ignoring the pull would feel unresponsive. A
finger that lies still, one that pushes a piece against a wall, and one that was in a slow drop at the
lock (it cannot step any more, ADR 0006) have shown nothing about the new piece.

**Rotation and hold do not count, and need not.** A rotation comes from a tap and a hold from an upward
swipe, and each ends its gesture: that touch has no drop left. Both still act on the piece in play, also
when the touch began before the lock.

**Why slow drops are left out too:** a flick begins with a soft drop, which is 20 times gravity. 60 ms
of it are 1 row at level 1, 3 at level 5, 8 at level 8 and 18, nearly the whole well, at level 10.

**What the rule lets through.** Synthetic swipes of 50 to 110 dp in 100 to 300 ms, 4000 per row, with an
automatic lock at a random moment while the finger is down, every step possible (per cent of the swipes
that drop the next piece, soft / hard):

| Swipe | No rules | Steps do not count | This rule |
|---|---|---|---|
| Sideways starting 0 to 75 degrees below, levelling out (the traces of #174) | 5.5 / 0 | 0 / 0 | 0 / 0 |
| Sideways, end curving down to 30 to 60 degrees | 0 / 0 | 0 / 0 | 0 / 0 |
| Sideways, end curving down to 60 to 90 degrees | 7.9 / 7.3 | 0 / 0 | 4.7 / 0.6 |
| Down, starting 30 to 50 degrees off vertical | 48 / 70 | 0 / 0 | 11 / 0.3 |

The last two rows are accepted: the same swipe does the same on a piece that was in play all along.
The 200 ms stop most of the hard drops, and the soft drops last 25 and 69 ms on average.

## Alternatives considered

- **Everything in the engine.** Exact to the millisecond, but it would need a "touch began" input, which
  is not a rule of the game, and the guard would have to go into `SavedGame`.
- **Everything in the ViewModel.** It sees a lock only after the tick, up to 100 ms late, while the next
  piece already falls fast.
- **In `GestureController`.** It would have to be told about locks, and its traces would no longer
  depend on the touch alone (ADR 0006).
- **The guard on every hard drop after any lock.** Simpler, but it would swallow the second of two quick
  hard drops.
- **Keep an ignored flick and apply it after the 200 ms.** It would drop the piece it was not meant for,
  only later.
- **Real time instead of `elapsedMs`.** It would run out during a pause.

- **A touch from before a lock never drops** (the first version of this change). Simplest, but it breaks
  "slide, then drop" whenever the piece before locks during the slide.
- **Decide when the input comes, not when it is applied.** Then a step waiting in the same frame would
  have to be predicted from the board.

## Consequences

- Fast play is unchanged: a hard drop after a hard drop is never ignored or delayed.
- A player who means the next piece and flicks within 200 ms of an automatic lock has to flick again.
  The value is a guess, `DropGuard.GUARD_MS`, to be tuned on the phone.
- Only the hard drop of such a flick is ignored. If it is a new touch, its short soft drop still counts,
  so that a slow drop never starts late or gets lost. By the figures above this can still take the next
  piece far down from about level 8 on; it does not lock and can be steered for the lock delay. Open, to
  be judged in play.
- `onInput` stays a plain queue. A future source of input that is not a touch gets no guard.
