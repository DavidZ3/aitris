# Mutation testing (PIT)

PIT (pitest) mutates the compiled `:engine` classes (flips a comparison, drops a call, changes a
return value) and re-runs the tests for each mutant. A mutant the tests do not fail on has
"survived" and points at a behavior no test pins down. This is the automated version of the
reviewer's manual mutation pass in [REVIEWING.md](../REVIEWING.md).

## Running it

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"   # Git Bash, see AGENTS.md section 2
./gradlew :engine:pitest
tools/pit_summary.sh            # score + surviving mutants grouped by class and line
```

- Reports: `engine/build/reports/pitest/index.html` (browsable) and `mutations.xml`.
- PIT is not wired into `build`, `check` or `test`. Run it by hand.
- Tooling: `info.solidsoft.pitest` Gradle plugin 1.19.0, PIT 1.31.0, `pitest-junit5-plugin` 1.2.3
  (the engine tests use `kotlin.test` on the JUnit Platform). Versions are in `gradle/libs.versions.toml`.
- Configuration is in `engine/build.gradle.kts` (`pitest { ... }`): target `dev.stackfall.engine.*`,
  default mutators, 8 threads.

### Reading line numbers

Kotlin inlines stdlib functions (`all`, `filter`, `forEachIndexed`, `checkNotNull`). Mutants inside
those inlined bodies are reported with line numbers copied from the stdlib, which can be larger than
the file (for example `Collision.kt:26`, but the file has 24 lines). The tables below name the
inlined function in that case.

## Baseline (measured on main 081c66c, Zen mode #192)

Measured on main at 081c66c, before the shared test helpers of #155. The mutant set, the score and
the survivors are the same after #155 (compared mutant by mutant from `engine/build/reports/pitest/mutations.xml`).
The numbers and line numbers here were updated from the #48 measurement, which had 515 mutations.

| Metric | Value |
|---|---|
| Mutations generated | 563 |
| Killed | 536 |
| Timed out (counted as detected) | 2 |
| Survived | 20 |
| No coverage | 5 |
| **Mutation score** | **538/563 = 95.6%** |
| Test strength (detected / covered) | 96% (538/558) |
| Line coverage of mutated classes | 100% (705/705) |
| Run time | 3 min 14 s for `./gradlew :engine:pitest --rerun-tasks` on this shared machine (measured on #48, not re-measured) |

Survivors: 25 non-killed mutants (20 survived, 5 no coverage): 24 equivalent, 1 gap.
"Equivalent" means no test could fail, with the reason. "Gap" means a test is missing. When in
doubt a mutant is marked "gap".

Note on the numbers: PIT's console line counts timed-out mutants as killed. This document reports
them separately: 536 killed plus 2 timed out is the same 538 detected mutations (538/563 = 95.6%).
The XML and `tools/pit_summary.sh` use the same split.

Previous baseline, main with #137: 447/465 = 96.1%, 15 survived, 3 no coverage. The 7 non-killed
mutants added since are all inside stdlib bodies inlined into `TSpinDetector.detect` and
`Rotator.rotateWithKick` (listed below); no mutant on a line of the T-spin code survives. Before
#137: 405/423 = 95.7%. Before #135 (main at 42803d3): 391/423 = 92.4%, 16 survived, 16 no coverage.
The #135 tests closed the 13 gaps that were listed for AutoShift, GameEvent, LockDelay and Scoring
in that baseline.

## Surviving mutants

### AutoShift.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 73 | `elapsedMs == dasMs` check removed in `step` | equivalent | When `elapsedMs == dasMs` the next line computes `(0) % arrMs == 0`, which is true, so it returns the same `Shift`. |

### Board.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 88 | `lock`: removed `Intrinsics.checkNotNullExpressionValue` | equivalent | Compiler-inserted null assertion on `copyOf()`, which never returns null. |
| 130 | `fromText`: removed `throwIndexOverflow` call (no coverage) | equivalent | Inlined `forEachIndexed`: only runs when the Int index overflows, impossible for at most 40 rows. |
| 130 | `fromText`: `index < 0` check replaced with false | equivalent | Same inlined overflow guard. |

### Collision.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 26 (x2) | `canPlace`: inlined `all` fast path (`this is Collection && isEmpty()`) disabled | equivalent | The fast path only shortcuts an empty list to true, and the loop over an empty list also returns true. A piece always has 4 cells. |

### Game.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 95 | `start`: `events.clear()` removed | equivalent | `events` is empty in READY: nothing adds to it before `start()` and `start()` runs only once from READY. |
| 127 | `tick`: early return when not PLAYING removed | equivalent | The input loop and the millisecond loop both break on the same status check and `events` was just cleared, so the result is the same empty-events snapshot. |
| 231 | `tryMove` returns true instead of false | equivalent | The only caller (`applyShift`) discards the return value. Cleanup candidate: make `tryMove` return Unit. |
| 236 | `tryMove` returns false instead of true | equivalent | Same: return value is never read. |
| 331 | `piece()`: `checkNotNull` check removed | equivalent | `piece()` is only called while PLAYING, when `active` is never null (invariant, see its KDoc). The guard is unreachable. |

### LineClear.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 31 (x2, one with no coverage) | `fullRows`: inlined `all` fast path disabled | equivalent | The receiver is an `IntRange`, which is not a `Collection`, so the fast path never runs. |
| 40 (x2, one with no coverage) | `clearRows`: inlined `forEachIndexed` Int overflow guard removed | equivalent | Only matters if the index overflows Int, impossible for 40 rows. |

### PieceQueue.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 44 | `restore`: `require(preview.isNotEmpty())` removed | gap (low value) | Equivalent by exception type only (message differs): an empty preview then reaches the constructor, whose `require(previewSize > 0)` throws the same exception type. A test asserting the message would kill it. |

### Rotator.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 59 (x2, one with no coverage) | `rotateWithKick`: inlined `forEachIndexed` Int overflow guard removed | equivalent | Only matters if the index overflows Int, impossible for at most 5 kick offsets. |

### Spawner.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 31 (x2) | `isLockOut`: inlined `all` fast path disabled | equivalent | `isNotEmpty()` is checked first, so the list is never empty and the fast path never applies. |

### TSpin.kt

| Line | Mutant | Verdict | Reason / missing test |
|---|---|---|---|
| 45 (x2) | `detect`: inlined `count` fast path (`this is Collection && isEmpty()`) disabled | equivalent | The list always has 4 corners, so the fast path never applies. |
| 47 (x3, one with no coverage) | `detect`: inlined `count` Int overflow guard (`throwCountOverflow`) removed or its boundary changed | equivalent | The count is 1 to 4 after each increment, so the guard never fires, with either boundary. |

## Follow-ups from the earlier gap list

All three follow-ups from the 42803d3 baseline are done by #135:

1. `AutoShift.opposite` hand-over in both orders: `GameInputTest.holdLeftThenPressRightReleaseRightResumesLeftWithoutImmediateMove` and `holdRightThenPressLeftReleaseLeftResumesRightWithoutImmediateMove`.
2. `GameEvent` payload accessors: asserted in `GameInputTest` (`hardDropEventReportsRowsDropped`, `pieceLockedEventReportsTypeAndCells`, `linesClearedEventReportsRowsPointsComboAndBackToBack`, `linesClearedEventReportsBackToBackQuad`, `levelUpEventReportsNewLevel`).
3. Constructor properties of `AutoShift`, `LockDelay` and `Scoring.startLevel`: `GameConfigTest.autoShiftExposesDasAndArr`, `lockDelayExposesDelayAndResetCap`, `scoringExposesStartLevelAndStartsAtIt`.

Open: `PieceQueue.kt:44` (low value, see above). A test that asserts the exception message of an empty
preview restore would kill it; not pursued because the message is not part of the spec.
