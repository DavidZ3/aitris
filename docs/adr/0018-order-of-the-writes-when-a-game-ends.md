# 0018. A finished game is written in order: result, statistics, then the saved game goes

Status: Accepted

References: APP.md section 10, #142, #57, #53, #160. Builds on ADR 0015, which says where these writes happen; this
record says in which order, and which games count.

## Context

When a game ends, three things change: the table of its mode, the lifetime statistics, and the saved game, which must
not be offered any more. The process can die at any moment, and a store can fail with an `IOException`. The menu
may ask for the saved game while these writes are still running. A Zen game never ends, so nothing would ever count it.

## Decision

All in `data/StoredGameRecords.kt`:

- **Order.** `onGameOver` writes the result, then the statistics, then removes the saved game. Each step catches its own
  `IOException`, so a failing one does not stop the next.
- **One at a time.** Every call runs inside one mutex, in the order the calls were made. The callers start them
  `UNDISPATCHED` and `NonCancellable` (`GameViewModel.report`, `abandonSavedGame` in `StackfallNavHost.kt`).
- **Reads wait.** `AppGraph.hasSavedGame` and `loadSavedGame()` go through `afterRecords`, so the menu does not
  offer a game that has just ended, and Continue does not load an older state.
- **What counts.** A game counts in the statistics when it ends, in every mode and for every reason. A game given up
  does not count, except a Zen game in which a piece was placed: `onAbandoned` reads the saved game, counts it
  and then removes it. "Quit to menu" gives nothing up. The best score leaves Zen out.

## Alternatives considered

- **One transaction for all three.** They are in one DataStore, so a single `edit` could do it, and a game could
  never be counted twice. But the stores would have to work on a shared `Preferences` object and not on their own key, a
  failure would lose everything and not one part, and tests could not replace one store. The gap it closes is a
  process death between two small writes.
- **Remove the saved game first.** Then nothing is ever counted twice, but a death in the gap loses the
  score. Losing a score is worse than a double entry.
- **A mark in the saved game or an id per game**, so that a second record of the same game is recognized.
  Correct, for one more field in the save and in every table.
- **Record from the event collector of the screen.** The collector misses events while the screen is gone (ADR 0007).
- **Count every abandoned game.** Simple to say. But then every restart after a bad start is a game
  played. The owner can change this; it is one condition in `countAbandoned`.
- **Count a Zen game at "Quit to menu".** Closer to what the player sees, but the game can be continued, and would be
  counted again.

## Consequences

- Only a pause writes the saved game, so what a process death between two of the writes does depends on whether the
  game was ever paused:
  - It was: the game is still offered as of its last pause, and can be recorded a second time. The same happens when the
    removal fails.
  - It was not: there is nothing to continue. If the result was written and the statistics were not, the game stays
    out of the statistics for good.

  The result is the first write, so a death between the writes never loses it. A death before that write is done
  does, unless the game was paused earlier and is played to its end again. Accepted.
- A statistics write that fails with an `IOException` is not tried again: the game stays out of the statistics.
- `onAbandoned` has the same gap for a Zen game: if the removal fails, or the process dies after the statistics were
  written, that game can be counted twice. Accepted, and rare.
- The statistics show a Zen game only once another game has been started.
- A game that is swept away with the process while PLAYING was saved by the pause that came with leaving the foreground.
  A crash during play loses what happened since the last pause, or the whole game if there was none.
- `onAbandoned` needs no arguments and decides from the stored game, so the caller must report a pause before it.
  `GameViewModel.pause()` does.
- All record writes wait for each other. They are small, and the player notices only the note on the game over
  screen, which appears when the answer is there.
