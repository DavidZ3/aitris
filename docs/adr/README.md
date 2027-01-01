# Architecture decision records

Each file records one decision that shapes the code: the context, what was decided, the
alternatives that were considered with their trade-offs, and the consequences we accept. The
overview is in [../ARCHITECTURE.md](../ARCHITECTURE.md).

Implementers follow these decisions. A change that contradicts an accepted ADR needs a new ADR in
the same PR (or before it) that supersedes the old one; the reviewer checks for it.

## Index

| # | Decision | Status |
|---|---|---|
| [0001](0001-pure-deterministic-engine-module.md) | A pure, deterministic engine module separate from Android | Accepted |
| [0002](0002-fixed-timestep-tick-on-the-compose-frame-clock.md) | Fixed 1 ms timestep, driven by the Compose frame clock from a ViewModel | Accepted |
| [0003](0003-immutable-snapshots-for-rendering.md) | Immutable snapshots for rendering | Accepted |
| [0004](0004-compose-canvas-for-rendering.md) | Compose `Canvas` for the playfield, Compose for everything else | Accepted |
| [0005](0005-pure-geometry-helpers.md) | Pure, tested geometry helpers extracted from composables | Accepted |
| [0006](0006-pure-gesture-controller-and-thin-modifier.md) | Gesture recognition as a pure `GestureController` plus a thin modifier | Accepted, "first pointer only" superseded by 0023 |
| [0007](0007-events-as-a-sharedflow-with-one-collector.md) | Game events as a `SharedFlow` consumed by one collector | Accepted |
| [0008](0008-preferences-datastore-with-json-and-fallbacks.md) | One Preferences DataStore, JSON via kotlinx.serialization, fallback on bad data | Accepted |
| [0009](0009-no-di-framework.md) | No dependency injection framework; manual construction | Accepted |
| [0010](0010-soundpool-for-effects-mediaplayer-for-music.md) | `SoundPool` for sound effects, `MediaPlayer` for music | Accepted |
| [0011](0011-generated-sound-effects-and-cc0-music.md) | Generated original sound effects and CC0 music | Accepted |
| [0012](0012-gestures-only-portrait-only.md) | Gestures only and portrait only (personal build) | Accepted |
| [0013](0013-testing-and-review-process.md) | Testing and review process: spec-first issues, separate reviewers, mutation passes | Accepted |
| [0014](0014-sideloaded-debug-apk-with-committed-debug-key.md) | Distribution: sideloaded debug APK signed with a committed debug key | Accepted, published build type superseded by 0021 |
| [0015](0015-game-records-seam-and-app-graph.md) | One seam for what a game leaves behind (`GameRecords`) and one app graph | Accepted |
| [0016](0016-frames-and-drawing-only-when-something-changes.md) | Frames only while PLAYING, drawing only when the picture changes | Accepted |
| [0017](0017-modes-as-data-in-one-engine-and-one-screen.md) | Modes are data: one engine, one ViewModel, one screen | Accepted |
| [0018](0018-order-of-the-writes-when-a-game-ends.md) | A finished game is written in order: result, statistics, then the saved game goes | Accepted |
| [0019](0019-the-daily-seed-is-the-local-day.md) | The seed of the daily challenge is the local day, and the game keeps it | Superseded: the mode was removed (#256) |
| [0020](0020-a-game-lost-with-the-process-returns-to-the-menu.md) | A paused game is saved; a game lost with the process returns to the menu | Accepted |
| [0021](0021-phone-build-is-a-non-debuggable-release-apk.md) | The phone gets a non-debuggable release APK, without R8 | Accepted |
| [0022](0022-a-drop-belongs-to-one-piece.md) | A drop belongs to one piece: soft drop ends in the engine, touches are checked in the ViewModel | Accepted |
| [0023](0023-a-newer-finger-takes-over-when-it-acts.md) | A newer finger takes over when it acts, not when it lands | Accepted |
| [0024](0024-a-board-cell-is-a-block-a-piece-type-or-junk.md) | A board cell is a `Block`: a piece type or junk | Accepted |
| [0025](0025-themes-sound-sets-and-tracks.md) | Themes reach the screens now; sound sets and tracks wait for their second one | Accepted |
| [0026](0026-voice-lines.md) | A voice says at most one thing about a lock, through a seam of its own | Accepted |

## Adding an ADR

1. Take the next free number and a short kebab-case title: `NNNN-title.md` (four digits).
2. Use the sections below. Keep `Status:` to the state alone and put sources on `References:`. Name real
alternatives and their honest trade-offs, and point at the files that embody the decision.
3. Add a row to the index above.
4. If it replaces an earlier decision, set the old one's status to `Superseded by NNNN` and link
   both ways. Do not delete or rewrite old ADRs; their history is the point.
5. Never use the em dash character (AGENTS.md 3.8).

Template:

```markdown
# NNNN. <Decision in a few words>

Status: Proposed | Accepted | Superseded by NNNN

References: <spec sections, issues and PRs>

Implementation: <only while the decision is not fully in the code: what is missing and which issue adds it>

## Context

What forces are at play: requirements, constraints, the problem.

## Decision

What we do, concretely, and where in the code it lives.

## Alternatives considered

- **<Option>.** What it would give, what it would cost, why not.

## Consequences

What becomes easier, what becomes harder, what we accept, and follow-up issues.
```
