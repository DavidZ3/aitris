# 0019. The seed of the daily challenge is the local day, and the game keeps it

Status: Superseded: the mode was removed (#256)

References: ENGINE.md sections 7 and 17, APP.md sections 10 and 11, #160.

## Context

The daily challenge gives one piece order per day, with a best score for each day. The app has no server and no
network permission. A game can run past midnight, or be continued days later. The engine must not read a clock
(ADR 0001).

## Decision

- The seed is the local date as an epoch day (`epochDay()` in `data/DailyScore.kt`). The engine's `Rng` mixes
  its state, so neighbouring days give unrelated orders (`DailyTest` pins two of them).
- The clock is read once, when the game is made from the menu (`newGameConfig` with `AppGraph.today`). "Restart"
  and "Play again" take the seed of the game they replace, also after Continue.
- **The seed is also the day of the result.** `StoredGameRecords` records under `config.seed`. The clock then
  decides only the words: "Best today" or "Best that day".
- One entry per day, the best one, for the 60 most recent days (`daily_scores`). Any number of tries.
  A daily score does not enter the Marathon table.

## Alternatives considered

- **The day from the clock at game over.** No meaning hidden in the seed. But a game that runs past midnight would be
  recorded for a day whose pieces it did not have.
- **UTC days.** The same challenge at the same moment everywhere. There is one player, and far from UTC
  the day would then change in the middle of the day.
- **A separate `day` field in `GameConfig`, with a hashed seed.** The day would be plain to read. It is one more
  field in the engine, the save and its tests, for a value that the seed already holds. The mixing of the
  generator makes the hash unnecessary.
- **An order from a server.** Could be compared with other players. There are none, and the app works offline.
- **One try per day.** More of a challenge, but one misread swipe would cost the day. #160 asked for any number
  of tries.

## Consequences

- `GameConfig.seed` has a second meaning in one mode. Whoever changes how a daily seed is made must also give the result
  another source for its day.
- **A change to `Rng`, `BagRandomizer` or the order of `PieceType.entries` changes the pieces of every day**,
  and a day played before and after an update is then two challenges with one best score. `DailyTest` fails on
  such a change.
- A phone whose clock is set forward shows a future day's pieces. Accepted, there is nobody to cheat.
- A daily game finished more than 60 kept days late is called a new best and is cut from the list at once. Accepted.
