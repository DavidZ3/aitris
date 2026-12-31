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
- **`game/DropGuard.kt` decides which drops of a touch are queued** (`GameViewModel.onTouchInput`). It is
  plain Kotlin and knows two things: how many locks there were when the finger went down, and when the
  latest lock was if no hard drop caused it. A touch from before a lock drops no later piece, neither
  hard nor slowly. For 200 ms after an automatic lock, a hard drop is ignored.
- The gesture modifier reports `onTouchStart`. `GestureController` is unchanged: it knows no pieces, and
  every trace gives the same inputs as before.

**The clock is `elapsedMs`,** the simulated time of the game. It stands still in a pause. The time of a
lock is that of the frame that shows it, so the guard is up to one frame longer than 200 ms after the
simulated lock. Nothing runs for it: two numbers are compared when a drop comes.

**A queued hard drop counts as a lock.** A finger can go down between a flick and the frame that applies
it. Without this, that touch would belong to the piece that is about to lock, and fast play would lose
drops.

**Old touches do not start a slow drop either.** The issue says "until a new touch starts another slow
drop". It matters at high levels: a flick begins with a soft drop, which is 20 times gravity. 60 ms of
it are 1 row at level 1, 3 at level 5, 8 at level 8 and 18, nearly the whole well, at level 10. The accepted
cost: a finger that slides one piece, stays down over its lock and slides the next one has to be
lifted before it can drop that one.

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

## Consequences

- Fast play is unchanged: a hard drop after a hard drop is never ignored or delayed.
- A player who means the next piece and flicks within 200 ms of an automatic lock has to flick again.
  The value is a guess, `DropGuard.GUARD_MS`, to be tuned on the phone.
- Only the hard drop of such a flick is ignored. If it is a new touch, its short soft drop still counts,
  so that a slow drop never starts late or gets lost. By the figures above this can still take the next
  piece far down from about level 8 on; it does not lock and can be steered for the lock delay. Open, to
  be judged in play.
- `onInput` stays a plain queue. A future source of input that is not a touch gets no guard.
