# 0015. One seam for what a game leaves behind, and one app graph

Status: Accepted

References: APP.md sections 1, 3, 10 and 11; ADRs 0007 and 0009; #34, #142.

Implementation: `StoredGameRecords` records the Marathon score only. The other methods and modes come
with #57 (saved games), #49 (Sprint times), #160 (daily challenge) and #53 (statistics).

## Context

Every mode and feature after #34 wants to write something when a game ends or is left: high scores,
saved games, Sprint times, daily scores, statistics. The plan until #142 gave `GameViewModel` one
nullable repository per feature, each with its own "do nothing when null" branch, and the rules for
which mode writes what would have lived in the ViewModel. Each nav destination also built the
repositories it needed.

Two things make the writes delicate. "Menu" right after game over cancels `viewModelScope`, so a
write must be able to outlive the screen. And two writes can depend on their order: a save for a new
game must not be removed by the clear that belongs to the previous one.

## Decision

- The ViewModel reports to `GameRecords` (`data/GameRecords.kt`): `onGameOver(config, final,
  reason)` returns a `GameOverSummary`, which `GameOverOverlay` shows. `NoGameRecords` is the default.
- `StoredGameRecords` decides per `GameMode` with a `when` that has no `else`, runs every method
  inside one `Mutex`, and turns an `IOException` of a store into `GameOverSummary.None`.
- `AppGraph` (`data/AppGraph.kt`) builds the repositories and `StoredGameRecords` over the one
  DataStore. `Context.appGraph()` keeps one instance per process. `StackfallNavHost` takes the graph
  as a parameter and hands its members to the screens and ViewModels.
- The ViewModel starts the call with `CoroutineStart.UNDISPATCHED` and `NonCancellable`, and drops
  the summary of a game that has been replaced.

## Alternatives considered

- **One nullable repository per feature.** The plan until now. No new types, but the constructor, the
  nav host and the tests grow with every feature, and no single place owns the order of the writes.
- **Hilt or Koin** (ADR 0009). Would build the graph for us, at the cost of annotation processing or
  run-time resolution, for a handful of objects.
- **Routing by mode in the ViewModel.** One class fewer, but the ViewModel would know every store, and
  the mode rules could only be tested by playing games.
- **Mode rules inside each repository.** Each repository would check whether a game is its business.
  The decision would be spread over many files, nothing would force a new mode to be considered, and
  the repositories could not order their writes against each other.

## Consequences

- A new mode does not compile until `StoredGameRecords` says what it records. A new mode or feature
  adds a branch, a summary type or a method, not a constructor parameter.
- All record writes wait for each other. They are a few small DataStore edits, so this is accepted.
- There must be one graph per process: a ViewModel outlives its activity, and two graphs would have
  two mutexes. `appGraph()` is for the main thread only.
- Screens keep their `store: HighScoreStore? = null` style defaults for tests and previews. The
  Settings screen also uses its default in the app until #36 adds the settings to the graph.
