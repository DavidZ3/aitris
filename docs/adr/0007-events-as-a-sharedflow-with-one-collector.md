# 0007. Game events as a `SharedFlow` consumed by one collector

Status: Accepted

References: PLAN.md decision 3, APP.md sections 3 and 9, #30, #31, #169.

## Context

Some reactions are not state: a sound when a piece locks, a haptic tick, a flash when rows clear,
submitting a score at game over. The snapshot only shows the result, not what happened in between
(several events can happen in one frame).

## Decision

- `Game.tick` and `Game.start` return the ordered list of `GameEvent`s of that call.
- `GameViewModel` re-emits each one with `tryEmit` into `MutableSharedFlow<GameEvent>(extraBufferCapacity = 64)`
  and exposes it as `events: SharedFlow<GameEvent>`.
- `GameScreen` has exactly one `LaunchedEffect(viewModel) { viewModel.events.collect { ... } }`
  that dispatches every event to the two screen-side consumers: the line flash and `GameFeedback` (#169), which
  passes it on to haptics and sound.
- Anything that must not miss an event (the result, the statistics and the saved game of a finished game, ADR
  0018) is handled inside the ViewModel when the event is produced, not by a UI collector.

## Alternatives considered

- **Callbacks on `Game`** (`onLock = { ... }`). Direct, but the engine would call into UI code during
  a tick and ordering with the snapshot would be implicit.
- **Events inside the snapshot** (`GameSnapshot.events`). One stream, but `StateFlow` conflates, so
  events would be lost or duplicated when snapshots are skipped or equal.
- **`Channel` instead of `SharedFlow`.** Guarantees delivery to one receiver and buffers while nobody
  listens, but then the first collector takes each event and a second consumer would steal events.
- **One collector per consumer.** Simple to add, but the dispatch order between consumers is
  undefined and each consumer needs its own lifecycle handling.
- **`MutableSharedFlow(replay = n)`.** Fixes the dropped early events (a late collector gets the last
  n), but a collector that restarts (screen re-entered) would replay old events and play their
  sounds and haptics twice; a small replay would need de-duplication, so it is not used.

## Consequences

- Events are best effort for the UI: with no subscriber (before the collector's `LaunchedEffect`
  runs, or after the screen leaves) they are dropped. `start()` runs in a separate effect from the
  collector, so the first `Spawned` can be dropped today; harmless because nothing reacts to it.
- `tryEmit` never suspends the frame loop; if a collector fell more than 64 events behind, newer
  events would be dropped silently. The collector runs on the main thread like the producer, so this
  needs a pathological frame. `GameViewModelTest` pins the buffer contract (#136).
- The single collector concentrates wiring in `GameScreen`. The `GameFeedback` seam keeps that to one call per
  event, and tests replace it with a fake.
- A new event costs nothing until something reacts to it: `BoardReset` (#192) is emitted, but no screen-side consumer
  uses it, and `TSpin` (#48) and `FullClear` (#266) only matter to a voice, which the app does not have yet (ADR 0026).
