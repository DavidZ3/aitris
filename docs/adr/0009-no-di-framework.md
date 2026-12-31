# 0009. No dependency injection framework; manual construction

Status: Accepted

References: APP.md section 1.

See also: [0015](0015-game-records-seam-and-app-graph.md) (#142) adds the hand-written `AppGraph`.
Repositories are now built there instead of where needed. The rest of this decision stands.

## Context

The app has one activity, one ViewModel and a few repositories over one DataStore. Implementer
agents need to understand construction from the code they are editing.

## Decision

No Hilt, Dagger, Koin or `Application` subclass. Repositories are cheap wrappers constructed where
needed, for example `HighScoreRepository(LocalContext.current.applicationContext.dataStore)`.
ViewModels with arguments are built with `viewModel { GameViewModel(...) }`. Collaborators that tests
replace are constructor parameters with production defaults (`GameViewModel(configFactory = ...)`,
`GameScreen(createFeedback = ...)`).

## Alternatives considered

- **Hilt.** Standard on Android, scopes ViewModels and singletons for free; adds annotation
  processing (KSP), generated code, an `Application` class and test runners, for a handful of objects.
- **Koin.** Lighter, runtime resolution; errors move from compile time to run time, and it is one more
  library to learn and pin.
- **A hand-written container (`AppGraph`).** Still manual, gives one place to construct things. Not
  needed at first; #142 added it when the number of repositories grew (ADR 0015).

## Consequences

- Construction is visible at the call site and needs no extra tooling.
- Construction was scattered over the destinations and screens until #142 gathered it in `AppGraph`. A new store is
  one line there.
- Default parameters double as test seams; `ScoresScreen` and
  `SettingsScreen` still build a repository of their own when a test passes none.
