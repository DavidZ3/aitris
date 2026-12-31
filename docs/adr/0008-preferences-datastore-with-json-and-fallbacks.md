# 0008. One Preferences DataStore, JSON via kotlinx.serialization, fallback on bad data

Status: Accepted

References: APP.md section 10, #104, #105, #106.

Implementation: the repositories exist and are tested. The high score
table is written and read (#34, #35), the settings are written and take effect in the game (#187,
#36), and a paused game is saved and continued (#57). Sprint times (#49), statistics (#53) and daily scores (#160)
are written and read through `JsonPreference`.

## Context

The app stores a handful of settings, a few short tables of results, totals, and at most one saved game. A sideloaded
build is updated in place many times; a bad or old stored value must never crash the game.

## Decision

- One Preferences DataStore named `"stackfall"`, always on the application context (APP.md 10;
  declared in `data/DataStore.kt`).
- Repositories take a `DataStore<Preferences>` in their constructor: `SettingsRepository`,
  `HighScoreRepository` (implements `HighScoreStore`), `SavedGameRepository`.
- Scalars use typed keys (one boolean per setting). Structured values are JSON strings via
  `kotlinx.serialization` with `Json { ignoreUnknownKeys = true }`: `high_scores` (list of
  `HighScore`) and `saved_game` (`SavedGameDto`, a serializable mirror of the engine's `SavedGame`).
- Reading never crashes: a missing key, a wrong type, an unknown enum name or unparseable JSON gives
  that key's default; an `IOException` reading the file counts as empty preferences; other errors
  propagate. `decodeSavedGame` additionally runs `Game.restore` and treats `IllegalArgumentException`
  as "no saved game".
- A damaged file is replaced by empty preferences (a corruption handler on the store); a write that
  fails with an `IOException` is caught by its caller (the Settings screen then shows what is stored).

## Alternatives considered

- **SharedPreferences.** Synchronous and familiar, but blocking IO on the main thread and no
  transactional read-modify-write (`submit` needs one to compute a rank).
- **Proto DataStore.** Typed schema and versioning, but needs protobuf code generation for three small
  records.
- **Room (SQLite).** Queries and migrations; overkill for ten scores and one save, and a schema to
  migrate on every change.
- **Files with JSON.** Simple, but atomic writes, concurrency and corruption handling would be ours.

## Consequences

- Repositories are tested on the JVM against a real file store (`PreferenceDataStoreFactory` in a
  `TemporaryFolder`); two stores on one file in one test can race, which made a test flaky until #133.
- The JSON layout is an on-disk schema without a version number. Golden tests pin its keys (#137), and
  new fields get defaults so old saves still decode, as the T-spin fields do (#48). ENGINE.md
  section 15 has that rule for the saved game (#140). It holds for the tables too: a list with one entry that
  does not decode reads as empty, and the next result replaces it.
- `Game.restore` rejects inconsistent saves (#137), so a damaged save reads as "no saved game" and does
  not crash later.
- The "wrong type falls back" rule is written once in `JsonPreference` for the newer keys, and three more times
  in the older repositories (lookup by key name in
  `HighScoreRepository`, `as?` casts in `SettingsRepository`, a caught `ClassCastException` in
  `SavedGameRepository`); unify when next touched.
- `allowBackup="false"`, so data does not survive an uninstall or a new phone. #227 asks whether that should stay.
- What a finished game writes, and in which order, is in ADR 0018.
