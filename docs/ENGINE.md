# Engine specification

This is the single source of truth for the game rules in the `:engine` module.
Issues refer to sections here by number (for example "ENGINE.md section 6").
If an issue and this document disagree, stop and ask: do not guess.

## 1. Module rules

- Gradle module `:engine`, Kotlin/JVM, package `dev.aitris.engine`.
- Sources: `engine/src/main/kotlin/dev/aitris/engine/`.
  Tests: `engine/src/test/kotlin/dev/aitris/engine/`.
- Kotlin standard library only. No Android, no `java.awt`, no coroutines, no
  `kotlin.random.Random`, no `System.currentTimeMillis()`/`nanoTime()`.
- Time is always passed in as milliseconds (`Long` or `Int`). Randomness always comes
  from `Rng` (section 7) with an explicit seed. The engine is fully deterministic.
- Public API classes get a short KDoc comment. Keep one top-level public type per file,
  file named after the type, unless a section says otherwise.
- Tests use `kotlin.test` (`import kotlin.test.Test`, `assertEquals`, `assertNull`, ...)
  running on JUnit 5. Run them with `./gradlew :engine:test`. (The catalog's
  `junit-platform-launcher` entry has no version on purpose: the JUnit BOM that `kotlin-test`
  brings in supplies it.)

## 2. Coordinates and dimensions

- The well is `Board.WIDTH = 10` columns by `Board.HEIGHT = 40` rows.
- Only the bottom `Board.VISIBLE_HEIGHT = 20` rows are drawn. Rows 20..39 are a hidden
  buffer above the visible area.
- `x` runs 0..9, left to right. `y` runs 0..39, **bottom to top** (y = 0 is the floor
  row, larger y is higher). Every offset in this document uses this "y up" convention.
- `data class Cell(val x: Int, val y: Int)` is used for every coordinate pair.

## 3. Piece types and shapes

```kotlin
enum class PieceType(val boxSize: Int) { I(4), O(2), T(3), S(3), Z(3), J(3), L(3) }   // this exact order; the randomizer depends on it
enum class Rotation { SPAWN, RIGHT, REVERSE, LEFT }
```

- `Rotation.cw()`: SPAWN -> RIGHT -> REVERSE -> LEFT -> SPAWN.
  `Rotation.ccw()` is the reverse.
- Each piece lives in a square bounding box of `boxSize` cells: I = 4, O = 2, all others = 3.
  Local cell coordinates are relative to the bottom-left corner of that box (y up).
- `PieceType.cells(rotation: Rotation): List<Cell>` returns the local cells **sorted by
  y ascending, then x ascending**. The full table (this is normative, tests must pin it):

| Type | SPAWN | RIGHT | REVERSE | LEFT |
|---|---|---|---|---|
| I | (0,2) (1,2) (2,2) (3,2) | (2,0) (2,1) (2,2) (2,3) | (0,1) (1,1) (2,1) (3,1) | (1,0) (1,1) (1,2) (1,3) |
| O | (0,0) (1,0) (0,1) (1,1) | same as SPAWN | same as SPAWN | same as SPAWN |
| T | (0,1) (1,1) (2,1) (1,2) | (1,0) (1,1) (2,1) (1,2) | (1,0) (0,1) (1,1) (2,1) | (1,0) (0,1) (1,1) (1,2) |
| S | (0,1) (1,1) (1,2) (2,2) | (2,0) (1,1) (2,1) (1,2) | (0,0) (1,0) (1,1) (2,1) | (1,0) (0,1) (1,1) (0,2) |
| Z | (1,1) (2,1) (0,2) (1,2) | (1,0) (1,1) (2,1) (2,2) | (1,0) (2,0) (0,1) (1,1) | (0,0) (0,1) (1,1) (1,2) |
| J | (0,1) (1,1) (2,1) (0,2) | (1,0) (1,1) (1,2) (2,2) | (2,0) (0,1) (1,1) (2,1) | (0,0) (1,0) (1,1) (1,2) |
| L | (0,1) (1,1) (2,1) (2,2) | (1,0) (2,0) (1,1) (1,2) | (0,0) (0,1) (1,1) (2,1) | (1,0) (1,1) (0,2) (1,2) |

How the table was derived (useful as a cross-check, not required in code): SPAWN is given,
and each clockwise step maps a local cell `(x, y)` to `(y, boxSize - 1 - x)`. O never changes.

Implementation hint: store the table as literal data (a `Map<Rotation, List<Cell>>` per
type or a `when`), not computed at runtime. Literal data is easier to check against the table.

## 4. Active piece

```kotlin
data class ActivePiece(val type: PieceType, val rotation: Rotation, val x: Int, val y: Int)
```

- `(x, y)` is the board position of the bounding box's bottom-left corner. It may be
  negative or beyond the board; only the cells must be in bounds.
- `cells(): List<Cell>`: each local cell from `type.cells(rotation)` plus `(x, y)`, in the
  same order as the local list.
- `moved(dx: Int, dy: Int): ActivePiece` returns a copy shifted by (dx, dy).
- `withRotation(rotation: Rotation, dx: Int = 0, dy: Int = 0): ActivePiece` returns a copy
  with the new rotation, shifted by (dx, dy).

## 5. Board

`Board` is **immutable**. Every change returns a new `Board`.

What fills a cell is a `Block` (file `Block.kt`, ADR 0024): a `PieceType`, or junk (section 17, CHEESE), which
no piece has put there. A free cell is null.

```kotlin
sealed interface Block { data object Junk : Block }   // enum class PieceType implements Block

class Board private constructor(private val cells: Array<Block?>) {   // index = y * WIDTH + x
    companion object {
        const val WIDTH = 10
        const val HEIGHT = 40
        const val VISIBLE_HEIGHT = 20
        fun empty(): Board
        fun fromText(text: String): Board
        internal fun fromCells(cells: List<Block?>): Board   // size WIDTH * HEIGHT, index y * WIDTH + x; copies the list
    }
    fun isInside(x: Int, y: Int): Boolean            // 0 <= x < WIDTH && 0 <= y < HEIGHT
    operator fun get(x: Int, y: Int): Block?         // throws IndexOutOfBoundsException if !isInside
    fun isFree(x: Int, y: Int): Boolean              // isInside && get == null
    fun isEmpty(): Boolean                           // every cell is null, in all 40 rows
    fun lock(piece: ActivePiece): Board              // sets every piece cell to piece.type; throws IllegalArgumentException if any cell is outside or occupied
    fun toText(rows: Int = VISIBLE_HEIGHT, shapeOnly: Boolean = false): String
    override fun equals(other: Any?): Boolean        // content equality
    override fun hashCode(): Int
    override fun toString(): String = toText()
}
```

Text format (used by `fromText`, `toText`, and all tests):

- One line per row, **top row first**, last line is y = 0.
- Each line is exactly 10 characters: `.` empty, `I O T S Z J L` a cell of that type,
  `X` a junk cell, `#` a filled cell whose type does not matter (stored as `PieceType.I`).
- `fromText` first applies `trimIndent()`, then drops blank lines. N lines fill rows
  y = N-1 down to 0; rows above are empty. Throws `IllegalArgumentException` if a line is
  not exactly 10 characters, contains another character, or N > 40.
- `toText(rows, shapeOnly)` prints rows y = rows-1 down to 0, joined with `\n`, no trailing
  newline. Letters for cells of a piece and `X` for junk, or `#` for every filled cell when `shapeOnly = true`.

Example: this board has an O at the bottom-left and a T to its right.

```
..........
..........
OO.T......
OOTTT.....
```

Collision helpers (file `Collision.kt`, extension functions):

```kotlin
fun Board.canPlace(piece: ActivePiece): Boolean   // every cell isFree
fun Board.dropDistance(piece: ActivePiece): Int   // largest d >= 0 with canPlace(piece.moved(0, -d)); requires canPlace(piece)
fun Board.ghostOf(piece: ActivePiece): ActivePiece = piece.moved(0, -dropDistance(piece))
fun Board.isGrounded(piece: ActivePiece): Boolean = !canPlace(piece.moved(0, -1))
```

Line clear helpers (file `LineClear.kt`, extension functions):

```kotlin
fun Board.fullRows(): List<Int>               // y of every row with all 10 cells filled, ascending
fun Board.clearRows(rows: List<Int>): Board   // remove those rows; every row above moves down by the number of removed rows below it; new empty rows appear at the top
```

## 6. Spawning and game over

`object Spawner` (file `Spawner.kt`):

- `fun spawn(type: PieceType): ActivePiece` returns rotation `SPAWN` at:
  - I, J, L, S, T, Z: `x = 3, y = 17` (cells occupy rows 18..19; I occupies row 19 only)
  - O: `x = 4, y = 18` (cells occupy columns 4..5, rows 18..19)
- `fun spawnOn(board: Board, type: PieceType): ActivePiece?` returns the first of `spawn(type)`, the same piece one
  row higher and the same piece two rows higher that `board.canPlace`, or null when none of the three fits.
  Rotation and `x` are unchanged. No cell of a raised piece is above row 21.
- `fun isLockOut(cells: List<Cell>): Boolean` is true when the list is not empty and **every**
  cell has `y >= Board.VISIBLE_HEIGHT` (an empty list returns false).

A game tops out in exactly two ways (Sprint and Cheese also end with `GOAL_REACHED`, a third way, section 17;
Zen never tops out, it clears the board instead, section 17):

- **Block out**: a new piece (from the queue or from hold) fits neither at its spawn position nor one or two rows
  above it (`spawnOn(board, type) == null`).
- **Lock out**: a piece locks with every cell above the visible area (`isLockOut`).
  Checked before clearing lines. In Sprint and Cheese, a lock that also reaches the goal is not a lock out
  (section 17).

## 7. Randomness

`class Rng(seed: Long)` (file `Rng.kt`) implements SplitMix64. Exact code:

```kotlin
class Rng(seed: Long) {
    var state: Long = seed
        private set

    fun nextLong(): Long {
        state += GOLDEN_GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_1
        z = (z xor (z ushr 27)) * MIX_2
        return z xor (z ushr 31)
    }

    /** Uniform-ish int in [0, bound). bound must be > 0. */
    fun nextInt(bound: Int): Int {
        require(bound > 0)
        return ((nextLong() ushr 1) % bound).toInt()
    }

    companion object {
        private val GOLDEN_GAMMA = 0x9E3779B97F4A7C15uL.toLong()
        private val MIX_1 = 0xBF58476D1CE4E5B9uL.toLong()
        private val MIX_2 = 0x94D049BB133111EBuL.toLong()
    }
}
```

Golden values: `Rng(0)` first three `nextLong()` are
`-2152535657050944081`, `7960286522194355700`, `487617019471545679`.
`Rng(42)` first five `nextInt(7)` are `2, 2, 0, 1, 3`.

`class BagRandomizer(seed: Long)` (file `BagRandomizer.kt`):

- Holds an `Rng(seed)` and a current bag (`ArrayDeque<PieceType>`).
- `fun next(): PieceType`: if the bag is empty, refill it: start from
  `PieceType.entries.toMutableList()` (order I O T S Z J L), then Fisher-Yates:
  `for (i in 6 downTo 1) { val j = rng.nextInt(i + 1); swap(list[i], list[j]) }`,
  then add the list to the bag in order. Return and remove the first element.
- Golden values: seed 42 gives the first 21 pieces `IOJLZSTIOJSTLZLITOJSZ`;
  seed 7 gives the first 14 pieces `LJTOSIZOZJITSL`.
- Restore support (added by #37, `internal`): `remaining` (the bag contents, at most 7, no
  duplicates), `rngState`, and `restore(rngState, remaining)`, which requires
  `remaining.size <= 7` and no duplicates. `PieceQueue.restore(randomizer, preview)` requires a
  non-empty preview and pulls nothing from the randomizer.

`class PieceQueue(private val randomizer: BagRandomizer, val previewSize: Int = 5)`
(file `PieceQueue.kt`):

- On construction, `require(previewSize > 0)`, then pulls `previewSize` pieces from the randomizer.
- `val preview: List<PieceType>`: the next `previewSize` pieces, soonest first (always full).
- `fun take(): PieceType`: removes and returns the first preview piece, then pulls one more
  from the randomizer so the preview stays full.

## 8. Gravity

`object Gravity` (file `Gravity.kt`):

```kotlin
fun msPerRow(level: Int): Double   // level is clamped to 1..20 first
    = 1000.0 * (0.8 - (lvl - 1) * 0.007).pow(lvl - 1)
```

Golden values (tests compare with tolerance 0.001):

| Level | ms per row | Level | ms per row |
|---|---|---|---|
| 1 | 1000.000000 | 11 | 42.976258 |
| 2 | 793.000000 | 12 | 28.217678 |
| 3 | 617.796000 | 13 | 18.153329 |
| 4 | 472.729139 | 14 | 11.439342 |
| 5 | 355.196928 | 15 | 7.058616 |
| 6 | 262.003550 | 16 | 4.263557 |
| 7 | 189.677245 | 17 | 2.520084 |
| 8 | 134.734731 | 18 | 1.457139 |
| 9 | 93.882249 | 19 | 0.823907 |
| 10 | 64.151585 | 20 | 0.455398 |

Level 0 or negative behaves as level 1; level 21+ behaves as level 20.

## 9. Rotation and wall kicks

`object Rotator` (file `Rotator.kt`):

```kotlin
fun rotate(board: Board, piece: ActivePiece, clockwise: Boolean): ActivePiece?
```

- O pieces never rotate: always return `null`.
- Target rotation is `piece.rotation.cw()` or `.ccw()`.
- Look up the kick list for (from, to) in the table below (I has its own table). Try each
  offset `(dx, dy)` in order; the first `candidate = piece.withRotation(to, dx, dy)` with
  `board.canPlace(candidate)` is returned. If none fit, return `null`.
- Offsets use y up (positive dy moves the piece up).

J, L, S, T, Z:

| From -> To | Test 0 | Test 1 | Test 2 | Test 3 | Test 4 |
|---|---|---|---|---|---|
| SPAWN -> RIGHT | (0,0) | (-1,0) | (-1,+1) | (0,-2) | (-1,-2) |
| RIGHT -> SPAWN | (0,0) | (+1,0) | (+1,-1) | (0,+2) | (+1,+2) |
| RIGHT -> REVERSE | (0,0) | (+1,0) | (+1,-1) | (0,+2) | (+1,+2) |
| REVERSE -> RIGHT | (0,0) | (-1,0) | (-1,+1) | (0,-2) | (-1,-2) |
| REVERSE -> LEFT | (0,0) | (+1,0) | (+1,+1) | (0,-2) | (+1,-2) |
| LEFT -> REVERSE | (0,0) | (-1,0) | (-1,-1) | (0,+2) | (-1,+2) |
| LEFT -> SPAWN | (0,0) | (-1,0) | (-1,-1) | (0,+2) | (-1,+2) |
| SPAWN -> LEFT | (0,0) | (+1,0) | (+1,+1) | (0,-2) | (+1,-2) |

I:

| From -> To | Test 0 | Test 1 | Test 2 | Test 3 | Test 4 |
|---|---|---|---|---|---|
| SPAWN -> RIGHT | (0,0) | (-2,0) | (+1,0) | (-2,-1) | (+1,+2) |
| RIGHT -> SPAWN | (0,0) | (+2,0) | (-1,0) | (+2,+1) | (-1,-2) |
| RIGHT -> REVERSE | (0,0) | (-1,0) | (+2,0) | (-1,+2) | (+2,-1) |
| REVERSE -> RIGHT | (0,0) | (+1,0) | (-2,0) | (+1,-2) | (-2,+1) |
| REVERSE -> LEFT | (0,0) | (+2,0) | (-1,0) | (+2,+1) | (-1,-2) |
| LEFT -> REVERSE | (0,0) | (-2,0) | (+1,0) | (-2,-1) | (+1,+2) |
| LEFT -> SPAWN | (0,0) | (+1,0) | (-2,0) | (+1,-2) | (-2,+1) |
| SPAWN -> LEFT | (0,0) | (-1,0) | (+2,0) | (-1,+2) | (+2,-1) |

Reference scenarios (verified against a reference implementation; use them as tests):

| # | Board | Piece before | Direction | Expected result |
|---|---|---|---|---|
| R1 | empty | T SPAWN (3,17) | CW | T RIGHT (3,17) (test 0) |
| R2 | empty | I LEFT (-1,5) | CW | I SPAWN (0,5) (test 1) |
| R3 | empty | T LEFT (8,5) | CW | T SPAWN (7,5) (test 1) |
| R4 | empty | T SPAWN (3,-1) | CW | T RIGHT (2,0) (test 2) |
| R5 | rows 0..5 completely filled except the 4 cells of T SPAWN (3,-1) | T SPAWN (3,-1) | CW and CCW | `null` both ways |
| R6 | board K below | Z RIGHT (1,1) | CW | Z REVERSE (2,3) (test 4) |
| R7 | board K below | J LEFT (2,2) | CW | J SPAWN (2,4) (test 3) |
| R8 | empty | O SPAWN (4,18) | CW | `null` |

Board K (5 lines, so the bottom line is y = 0):

```
..........
###.......
#.........
#..#######
#...######
```

## 10. Lock delay

`class LockDelay(val delayMs: Int = 500, val maxResets: Int = 15)` (file `LockDelay.kt`).
State: `timerMs: Int`, `resets: Int` (both readable, privately settable).

- `fun onNewPiece()`: `timerMs = 0; resets = 0`.
- `fun onReachedNewLowestRow()`: `timerMs = 0; resets = 0`.
- `fun onSuccessfulMoveOrRotate(wasGrounded: Boolean)`: if `wasGrounded && resets < maxResets`
  then `timerMs = 0; resets++`. Otherwise nothing.
- `fun step(grounded: Boolean, dtMs: Int = 1): Boolean`: if not grounded, `timerMs = 0` and
  return false. Otherwise `timerMs += dtMs` and return `timerMs >= delayMs` (true means
  "lock now").

## 11. Auto-shift (DAS / ARR)

Holding left or right moves once immediately, waits `dasMs`, then repeats every `arrMs`.

```kotlin
enum class Direction { LEFT, RIGHT }
data class Shift(val direction: Direction, val toWall: Boolean)
class AutoShift(val dasMs: Int = 170, val arrMs: Int = 50)   // file AutoShift.kt, all three types in it
```

State: `leftHeld`, `rightHeld`, `active: Direction?`, `elapsedMs: Int`.

- `fun press(direction: Direction): Shift`: mark it held, `active = direction`,
  `elapsedMs = 0`, return `Shift(direction, toWall = false)` (the caller moves one column now).
  Pressing a direction that is already held behaves exactly like a fresh press (the UI never
  sends key repeats, so this only matters for robustness).
- `fun release(direction: Direction)`: mark it not held. If `active == direction`: if the
  other direction is still held, `active = other` and `elapsedMs = 0` (no immediate move);
  otherwise `active = null`.
- `fun step(): Shift?` advances exactly 1 ms:
  ```
  if (active == null) return null
  elapsedMs += 1
  if (elapsedMs < dasMs) return null
  if (arrMs == 0) return Shift(active, toWall = true)
  if (elapsedMs == dasMs) return Shift(active, toWall = false)
  return if ((elapsedMs - dasMs) % arrMs == 0) Shift(active, toWall = false) else null
  ```
- Example, DAS 170 / ARR 50, left pressed at t = 0 and held: moves at t = 0 (from `press`),
  170, 220, 270, 320, ...

## 12. Scoring and levels

`class Scoring(val startLevel: Int = 1, val levelLocked: Boolean = false)` (file `Scoring.kt`). Readable state:
`score: Long = 0`, `lines: Int = 0`, `level: Int = startLevel`, `combo: Int = -1`,
`backToBackActive: Boolean = false`.

```kotlin
data class LockScore(val points: Int, val linesCleared: Int, val combo: Int, val backToBack: Boolean, val levelUp: Boolean)
```

- `fun onSoftDropRow()`: `score += 1`.
- `fun onHardDrop(rows: Int)`: `score += 2 * rows`.
- `fun onLock(linesCleared: Int, tSpin: TSpinKind = TSpinKind.NONE, fullClear: Boolean = false): LockScore`
  (linesCleared in 0..4; `tSpin` and `baseFor` are defined in section 16.3, `fullClearBonus` below):
  ```
  val levelBefore = level
  if (linesCleared == 0) {
      combo = -1
      val points = baseFor(0, tSpin) * levelBefore   // 0 unless tSpin != NONE
      score += points
      return LockScore(points, 0, -1, false, false) // the back-to-back chain is not touched
  }
  var base = baseFor(linesCleared, tSpin) * levelBefore   // NONE: intArrayOf(0, 100, 300, 500, 800)[linesCleared]
  val chainLock = linesCleared == 4 || tSpin != TSpinKind.NONE
  val b2b = chainLock && backToBackActive
  if (b2b) base = base * 3 / 2
  backToBackActive = chainLock       // a 1-3 line clear that is not a T-spin breaks the chain
  combo += 1
  val comboPoints = if (combo >= 1) 50 * combo * levelBefore else 0
  val fullClearPoints = if (fullClear) fullClearBonus(linesCleared, b2b) * levelBefore else 0
  val points = base + comboPoints + fullClearPoints
  score += points
  lines += linesCleared
  if (!levelLocked) level = startLevel + lines / 10   // levelLocked: section 17
  return LockScore(points, linesCleared, combo, b2b, level > levelBefore)
  ```

Worked example at level 1, fresh `Scoring()`: lock clearing 4 -> 800 (combo 0, no b2b).
Next lock clearing 4 -> 1200 b2b + 50 combo = 1250. Next lock clearing 0 -> 0, combo
back to -1, b2b chain kept. Next lock clearing 4 -> 1200 b2b, combo 0 -> 1200.
Total 3250, lines 12, level 2.

**Full clear.** A clear that leaves no block on the board (section 14.4) has a bonus on top of its own points, times the
level before the lock. `fullClearBonus(linesCleared, backToBack)` is:

| Lines | 1 | 2 | 3 | 4 | 4, back to back |
|---|---|---|---|---|---|
| Bonus | 800 | 1200 | 1800 | 2000 | 3200 |

- A T-spin counts by its lines, mini or full. Only four lines have a bonus of their own for back to back (`b2b`).
- The x3/2 of back to back applies to the base, not to the bonus. The combo points are added to both.
- The bonus is part of `LockScore.points`. It neither starts nor breaks a back to back chain or a combo.
- A lock that clears nothing has no bonus, whatever `fullClear` says.

| Full clear with | Level | Combo before | Points |
|---|---|---|---|
| 1 line | 1 | -1 | 100 + 800 = 900 |
| 2 lines | 1 | 0 | 300 + 50 + 1200 = 1550 |
| 4 lines | 3 | -1 | (800 + 2000) x 3 = 8400 |
| 4 lines, back to back | 1 | -1 | 1200 + 3200 = 4400 |
| T-spin double | 1 | -1 | 1200 + 1200 = 2400 |
| T-spin double, back to back | 1 | -1 | 1800 + 1200 = 3000 |

## 13. Hold

`class HoldSlot` (file `HoldSlot.kt`):

```kotlin
data class HoldOutcome(val previouslyHeld: PieceType?)
class HoldSlot {
    var held: PieceType? = null; private set
    var available: Boolean = true; private set
    fun hold(current: PieceType): HoldOutcome?   // null if !available. Otherwise: outcome = HoldOutcome(held); held = current; available = false
    fun onPieceLocked()                           // available = true
}
```

The game spawns `outcome.previouslyHeld` (fresh, as every new piece, section 14.4) or, if that is null,
takes the next piece from the queue.

## 14. Game

Files: `GameConfig.kt`, `GameStatus.kt`, `Input.kt`, `GameEvent.kt`, `GameSnapshot.kt`, `GameStats.kt`,
`Game.kt`.

```kotlin
data class GameConfig(
    val seed: Long,
    val startLevel: Int = 1,
    val dasMs: Int = 170,
    val arrMs: Int = 50,
    val lockDelayMs: Int = 500,
    val maxLockResets: Int = 15,
    val softDropFactor: Int = 20,
    val previewSize: Int = 5,
    val mode: GameMode = GameMode.MARATHON,   // section 17
    val sprintGoal: Int = 40,                 // section 17
    val cheeseGoal: Int = 100,                // section 17
)

enum class GameStatus { READY, PLAYING, PAUSED, GAME_OVER }

sealed interface Input {
    data object MoveLeftPressed : Input
    data object MoveLeftReleased : Input
    data object MoveRightPressed : Input
    data object MoveRightReleased : Input
    data object SoftDropPressed : Input
    data object SoftDropReleased : Input
    data object RotateCw : Input
    data object RotateCcw : Input
    data object HardDrop : Input
    data object Hold : Input
}

enum class GameOverReason { BLOCK_OUT, LOCK_OUT, GOAL_REACHED }   // GOAL_REACHED: section 17

sealed interface GameEvent {
    data class Spawned(val type: PieceType) : GameEvent
    data object Moved : GameEvent
    data object Rotated : GameEvent
    data class HardDropped(val rows: Int) : GameEvent
    data class Held(val type: PieceType) : GameEvent
    data class PieceLocked(val type: PieceType, val cells: List<Cell>) : GameEvent
    data class TSpin(val kind: TSpinKind, val lines: Int) : GameEvent  // section 16
    data class LinesCleared(val rows: List<Int>, val points: Int, val combo: Int, val backToBack: Boolean) : GameEvent
    data object FullClear : GameEvent                                   // section 14.4
    data class LevelUp(val level: Int) : GameEvent
    data class JunkAdded(val rows: Int) : GameEvent                     // section 17
    data object BoardReset : GameEvent                                  // section 17
    data class GameOver(val reason: GameOverReason) : GameEvent
}

data class GameSnapshot(
    val status: GameStatus,
    val board: Board,
    val active: ActivePiece?,     // null when READY or GAME_OVER
    val ghost: ActivePiece?,      // board.ghostOf(active), null when active is null
    val hold: PieceType?,
    val holdAvailable: Boolean,
    val next: List<PieceType>,    // queue preview, previewSize long
    val score: Long,
    val level: Int,
    val lines: Int,
    val combo: Int,                // scoring.combo
    val backToBack: Boolean,         // scoring.backToBackActive
    val elapsedMs: Long,          // ms of PLAYING time simulated so far
    val stats: GameStats = GameStats(),  // file GameStats.kt
    val mode: GameMode = GameMode.MARATHON,        // config.mode (section 17)
    val gameOverReason: GameOverReason? = null,    // set exactly when status is GAME_OVER
    val linesLeft: Int? = null,   // lines still to clear in a mode with a goal (section 17), else null
)

data class GameStats(val pieces: Int = 0, val singles: Int = 0, val doubles: Int = 0, val triples: Int = 0, val quads: Int = 0)

data class TickResult(val snapshot: GameSnapshot, val events: List<GameEvent>)

class Game(val config: GameConfig, initialBoard: Board = Board.empty()) {   // initialBoard exists for tests
    val status: GameStatus
    fun snapshot(): GameSnapshot
    fun start(): TickResult                                    // READY -> PLAYING; spawns the first piece
    fun pause()                                                // PLAYING -> PAUSED; otherwise no-op
    fun resume()                                               // PAUSED -> PLAYING; otherwise no-op
    fun tick(dtMs: Long, inputs: List<Input> = emptyList()): TickResult
}
```

`GameStats` counts what the player has done; no rule reads it. `pieces` goes up by one on every lock,
including a lock that ends the game or resets a Zen board. A held piece is not counted. The clear
counters agree with `lines`: a clear is counted exactly when its rows are added to `lines`, so a
lock-out (also one that resets a Zen board) counts one piece and no clear even if rows were full,
while a lock that reaches the goal is counted even
if it would also have locked out (section 17).

`pause()` (PLAYING only) releases every held input: both auto-shift directions and soft drop.
Soft drop is released only if it was held, and then `gravityAccumulator` is reset with it, as for
`SoftDropReleased`. Otherwise `gravityAccumulator` is kept, so gravity continues where it stopped
after `resume()`. No events are emitted.

Construction uses `initialBoard` as the board and creates `PieceQueue(BagRandomizer(config.seed), config.previewSize)`,
`HoldSlot()`, `Scoring(config.startLevel, levelLocked = config.mode != MARATHON)` (section 17),
`LockDelay(config.lockDelayMs, config.maxLockResets)`,
`AutoShift(config.dasMs, config.arrMs)`. Status is READY, nothing is spawned yet.

`start()` when not READY throws `IllegalStateException`. Otherwise status = PLAYING,
`addJunk(clearedLines = false)` (only in CHEESE, section 17), `spawnNext(queue.take())`, returns the snapshot
plus events (`Spawned`, in CHEESE after `JunkAdded`).

### 14.1 tick

- `dtMs < 0` throws `IllegalArgumentException`.
- If status is not PLAYING: return the current snapshot and no events; inputs are dropped.
- Otherwise:
  1. Apply each input in list order (14.3). Stop early if the game ends.
  2. Then run `dtMs` steps of exactly 1 ms each (14.2). Stop early if the game ends.
- Events from all of the above are returned in the order they happened.

Because time is simulated in 1 ms steps, `tick(1000)` once and `tick(1)` a thousand times
produce identical state when there is no input.

### 14.2 One 1 ms step

```
1. shift = autoShift.step(); if (shift != null) applyShift(shift)
2. gravity:
     interval = Gravity.msPerRow(level) / (if (softDropHeld) softDropFactor else 1)
     gravityAccumulator += 1.0
     while (gravityAccumulator >= interval) {
         if (board.isGrounded(active)) { gravityAccumulator = 0.0; break }
         active = active.moved(0, -1); gravityAccumulator -= interval
         if (softDropHeld) scoring.onSoftDropRow()
         if (active.y < lowestY) { lowestY = active.y; lockDelay.onReachedNewLowestRow() }
     }
3. if (lockDelay.step(board.isGrounded(active), 1)) lockActive()
4. elapsedMs += 1
```

### 14.3 Inputs

Helper `tryMove(dx)`: `wasGrounded = board.isGrounded(active)`; if
`board.canPlace(active.moved(dx, 0))`, apply it, call
`lockDelay.onSuccessfulMoveOrRotate(wasGrounded)`, emit `Moved`, return true; else false.

Anything that changes the piece's position clears `lastActionWasRotation` (section 16.2).

`applyShift(shift)`: dx = -1 for LEFT, +1 for RIGHT. If `!shift.toWall`, `tryMove(dx)`.
If `toWall`, move repeatedly until blocked; if it moved at least once, call
`onSuccessfulMoveOrRotate(wasGrounded)` once and emit a single `Moved`.

| Input | Effect |
|---|---|
| MoveLeftPressed / MoveRightPressed | `applyShift(autoShift.press(dir))` |
| MoveLeftReleased / MoveRightReleased | `autoShift.release(dir)` |
| SoftDropPressed | `softDropHeld = true; gravityAccumulator = 0.0` |
| SoftDropReleased | if `softDropHeld`: `softDropHeld = false; gravityAccumulator = 0.0`. Otherwise nothing, so a release that comes after the lock does not delay the next piece |
| RotateCw / RotateCcw | `wasGrounded`; `Rotator.rotateWithKick(...)`; if non-null: apply, set `lastActionWasRotation` and `lastKickIndex` (section 16.2), `onSuccessfulMoveOrRotate(wasGrounded)`, emit `Rotated`, update `lowestY` like gravity does |
| HardDrop | `d = board.dropDistance(active)`; move down d; `scoring.onHardDrop(d)`; emit `HardDropped(d)`; `lockActive()` |
| Hold | `outcome = holdSlot.hold(active.type)`; if null ignore (no event). Else emit `Held(active.type)`, then `spawnNext(outcome.previouslyHeld ?: queue.take())` |

**Soft drop ends when its piece locks** (ADR 0022), however it locks: the next piece falls at normal
speed until `SoftDropPressed` comes again. A hold does not end it. Auto-shift is **not** reset when a
new piece spawns (holding left keeps moving the next piece too).

### 14.4 Locking and spawning

```
lockActive():
    piece = active
    tSpin = TSpinDetector.detect(board, piece, lastActionWasRotation, lastKickIndex)   // before the lock
    board = board.lock(piece); softDropHeld = false; emit PieceLocked(piece.type, piece.cells())
    stats.pieces += 1                                    // also on a lock that ends the game
    rows = board.fullRows()
    junkRows = number of rows that are junk              // section 17, 0 in every mode but CHEESE
    goalReached = SPRINT: scoring.lines + rows.size >= config.sprintGoal
                  CHEESE: junk.cleared + junkRows >= config.cheeseGoal      // section 17
                  other modes: false
    if (!goalReached && Spawner.isLockOut(piece.cells())) {
        if (config.mode != ZEN) { gameOver(LOCK_OUT); return }
        resetBoard(); holdSlot.onPieceLocked(); spawnNext(queue.take()); return
    }
    if (tSpin != NONE) emit TSpin(tSpin, rows.size)
    if (rows.isNotEmpty()) board = board.clearRows(rows)
    fullClear = rows.isNotEmpty() && board.isEmpty()     // after the clear, before new junk
    ls = scoring.onLock(rows.size, tSpin, fullClear)
    count rows.size (1..4) in stats.singles / doubles / triples / quads   // together with lines
    junk.cleared += junkRows
    if (rows.isNotEmpty()) emit LinesCleared(rows, ls.points, ls.combo, ls.backToBack)
    if (fullClear) emit FullClear
    if (ls.levelUp) emit LevelUp(scoring.level)
    holdSlot.onPieceLocked()
    if (goalReached) { gameOver(GOAL_REACHED); return }
    addJunk(clearedLines = rows.isNotEmpty())            // CHEESE only, section 17; may emit JunkAdded
    spawnNext(queue.take())

spawnNext(type):
    piece = Spawner.spawnOn(board, type)                // section 6: spawn position, then 1 and 2 rows higher
    if (piece == null) {
        if (config.mode != ZEN) { gameOver(BLOCK_OUT); return }
        resetBoard()
        piece = Spawner.spawn(type)                     // always fits an empty board
    }
    active = piece; lowestY = piece.y; lastActionWasRotation = false; lastKickIndex = 0
    gravityAccumulator = 0.0; lockDelay.onNewPiece()
    emit Spawned(type)

resetBoard(): board = Board.empty(); scoring.combo = -1; emit BoardReset

gameOver(reason): status = GAME_OVER; gameOverReason = reason; active = null; emit GameOver(reason)
```

A **full clear** is a clear after which all 40 rows are empty, so one block above the visible rows prevents it. Its points
(section 12) are in `LinesCleared.points`, and `FullClear` follows at once. It can be a T-spin, four lines and back to back at the same
time, and the lock that reaches a goal (then `GameOver(GOAL_REACHED)` follows). The empty board of a new game and of
`resetBoard()` is none.

### 14.5 Reference facts for tests

- Seed 42: first piece I, preview after `start()` is `[O, J, L, Z, S]`.
- Seed 42, after `start()`: active is `I SPAWN (3,17)`, ghost is `I SPAWN (3,-2)`.
- Seed 42, `start()` then `tick(1000)`: active is at y = 16 (fell exactly one row at level 1).
- Seed 42, `start()` then `tick(0, listOf(HardDrop))`: score 38 (19 rows x 2), row y = 0 is
  `...IIII...`, events are `HardDropped(19)`, `PieceLocked(I, ...)`, `Spawned(O)`.
- Seed 42, `start()` then `tick(0, listOf(Hold))`: hold = I, active is O at (4,18),
  `holdAvailable = false`; a second `Hold` in the same tick produces no event.
- Seed 42, `start()` then `tick(19498)`: active is still `I SPAWN (3,-2)` (it reached the
  floor at 19000 ms and has been grounded for 499 ms). One more `tick(1)` locks it:
  events `PieceLocked(I, ...)`, `Spawned(O)`.
- Seed 42 with an initial board whose row 0 is `###....###`: `start()` then `tick(19499)`
  gives events `PieceLocked`, `LinesCleared(rows = [0], points = 900, combo = 0, backToBack = false)`,
  `FullClear`, `Spawned(O)`; score 900; the board is empty afterwards.
- Seed 42 with an initial board whose rows 18 to 21 are all `.#########`: `start()` returns
  events `[GameOver(BLOCK_OUT)]` and status is GAME_OVER.
- Seed 42, `start()`, `tick(0, listOf(MoveLeftPressed))`: active x = 2. Then ticking 1 ms at a
  time with left still held, `Moved` events occur at 170 ms and 220 ms, after which the piece is
  at x = 0 against the wall.
- Seed 42, `start()`, `tick(0, listOf(SoftDropPressed))`, `tick(50)`: active y = 16, score 1.
  After a further `tick(50)`: y = 15, score 2.
- Seed 42, `start()`, `tick(19000)` (grounded now), `tick(399)`, then
  `tick(0, listOf(MoveLeftPressed, MoveLeftReleased))`: piece at x = 2, lock timer reset. It
  then locks exactly 500 ms later (still active after `tick(499)`, locked after one more `tick(1)`).

## 15. Save and restore

File: `SavedGame.kt`, plus `internal` restore helpers in the classes named below (section 7 for
the randomizer and queue).

`SavedGame` is a plain data class holding everything needed to rebuild an identical game:

| Field | Source in `Game` |
|---|---|
| `config` | the `GameConfig` the game was built with |
| `boardText` | `board.toText(rows = Board.HEIGHT)` (all 40 rows, top row first) |
| `active` | the active piece (type, rotation, x, y), or null |
| `hold`, `holdAvailable` | `HoldSlot.held`, `HoldSlot.available` |
| `preview` | `PieceQueue.preview` |
| `bagRemaining`, `rngState` | `BagRandomizer.remaining`, `BagRandomizer.rngState` |
| `score`, `lines`, `level`, `combo`, `backToBack` | `Scoring` (`backToBack = backToBackActive`) |
| `elapsedMs` | elapsed playing time |
| `gravityAccumulator` | gravity progress toward the next row |
| `lowestY` | lowest row the active piece has reached (section 10) |
| `lockTimerMs`, `lockResets` | `LockDelay.timerMs`, `LockDelay.resets` |
| `lastActionWasRotation`, `lastKickIndex` | the T-spin state of the active piece (section 16.2); default `false` and `0` |
| `stats` | the `GameStats` counters; default all zero |
| `junk` | `JunkState(cleared, rngState)` of a CHEESE game (section 17): the cleared junk rows and the state of the generator of the holes; null in every other mode, which is the default |

- `Game.save()`: throws `IllegalStateException` unless the status is PLAYING or PAUSED.
- `Game.restore(saved)` (companion): builds a game from `saved.config` and the board, then
  restores the randomizer, queue, hold slot, scoring, lock delay, active piece, gravity
  accumulator, `lowestY`, `lastActionWasRotation`, `lastKickIndex` and `elapsedMs` from `saved`. Its
  status is PAUSED.
- Validation: `restore` throws `IllegalArgumentException` when `saved` is inconsistent, so a bad
  stored game is refused instead of crashing the first `tick` (the app treats the exception as
  "no saved game"). The `config` rules are checked first, before a game is built, because building
  one allocates `previewSize` pieces; the other rules are checked once the board text has been
  parsed. All ranges are inclusive:

  | Field | Valid |
  |---|---|
  | `config.previewSize` | 1 to 100 |
  | `config.startLevel` | 1 or more |
  | `config.sprintGoal`, `config.cheeseGoal` | 1 or more (`GameConfig` itself refuses less) |
  | `boardText` | no full row (a full row is cleared by the lock that fills it) |
  | `active` | not null (a saved game is always PLAYING or PAUSED, which always has a piece), and every cell of it is inside the 10 x 40 board and free |
  | `level` | 1 or more |
  | `lines` | 0 or more |
  | `score` | 0 or more |
  | `combo` | -1 or more (-1 means no combo) |
  | `lockResets` | 0 or more |
  | `lockTimerMs` | 0 to `config.lockDelayMs` |
  | `gravityAccumulator` | finite (not NaN, not infinite) and 0.0 or more |
  | `elapsedMs` | 0 or more |
  | each counter of `stats` | 0 or more (not checked against `lines`: an older save has lines and no counters) |
  | `lastKickIndex` | 0 to 4 (the kick tests of section 9) |
  | `junk` | set in a CHEESE game, null in every other, whose board also has no junk cell |
  | `junk.cleared` | 0 to `config.cheeseGoal - 1`, and together with the junk rows on the board at most `config.cheeseGoal` |

  Board text that does not parse, an empty `preview` and a `bagRemaining` of more than seven
  pieces or with duplicates are rejected by their own parsers.
  `lastActionWasRotation` needs no rule of its own: the `active` rule already requires a piece.
  A stored game written before T-spins has neither T-spin field and restores with the defaults.
  A Sprint game with `lines >= sprintGoal`, which `save()` never produces, is accepted: its next lock
  ends it with `GOAL_REACHED`.
  A stored game written before the counters has no `stats` and restores with all of them zero.
  One written before CHEESE has no `junk` and no `cheeseGoal`, and no `X` on its board; it restores as it is.
  Not guarded: a `score` or `lines` at its type's maximum overflows in later play (accepted).
- Not saved: held keys. A restored game has no direction held for auto-shift and soft drop
  released (`pause()` releases them; a resumed player presses again).
- Contract: for any game in PLAYING or PAUSED with nothing held, `restore(save())` has an equal
  `snapshot()`, and after `resume()` both games return identical `tick` results for any inputs.
- State checklist: a change that adds mutable state to `Game`, to a class `Game` holds (lock delay,
  scoring, hold slot, queue, randomizer, board, auto-shift), or a field to `GameConfig` must, in the
  same PR: add it to `SavedGame`, to `Game.save()` and `Game.restore`, to `SavedGameDto` (or
  `GameConfigDto`) and its mapping functions in `SavedGameRepository.kt`, and to the golden JSON and
  key-set tests from #137; give a new DTO field a default equal to the old behavior (for example
  `mode: String = "MARATHON"`) so saves written before the change still decode; and add a test that
  saves in the state the new field describes and checks the restored game continues identically.
  `restoreAtManyCheckpointsContinuesIdentically` (`SaveRestoreTest`) compares the saved state and the
  private state of both games by reflection, at 685 save points: 340 in each of two scripts, and five
  fixture states after line clears, a level-2 combo with back-to-back, a kicked rotation, a Sprint and a Cheese game. It finds a
  field that was not saved only when the scripts change that field before a save point. A field that
  only matters in a state the scripts do not reach needs its own test, or new save points.
  Exception: the reason of a game over (`GameSnapshot.gameOverReason`) is not saved. `save()` works only
  while PLAYING or PAUSED, where it is always null.

## 16. T-spins

Files: `Rotator.kt`, `TSpin.kt`, `Scoring.kt`, `GameEvent.kt`, `Game.kt`, `SavedGame.kt`.

```kotlin
// Rotator
fun rotateWithKick(board: Board, piece: ActivePiece, clockwise: Boolean): Pair<ActivePiece, Int>?  // piece and kick test index 0..4
// rotate(...) returns rotateWithKick(...)?.first

enum class TSpinKind { NONE, MINI, FULL }
object TSpinDetector { fun detect(board: Board, piece: ActivePiece, lastActionWasRotation: Boolean, lastKickIndex: Int): TSpinKind }
// Scoring
fun onLock(linesCleared: Int, tSpin: TSpinKind = TSpinKind.NONE, fullClear: Boolean = false): LockScore   // fullClear: section 12
// GameEvent
data class TSpin(val kind: TSpinKind, val lines: Int) : GameEvent
```

### 16.1 Detection

`detect` takes the board **before** the piece is locked. It returns `NONE` unless the piece is a T
and `lastActionWasRotation` is true.

- Corners: the four cells diagonal to the T's center `(x + 1, y + 1)`: `A = (x, y + 2)`,
  `B = (x + 2, y + 2)`, `C = (x, y)`, `D = (x + 2, y)`. A corner counts as filled if it is outside
  the board or occupied.
- Front corners depend on the rotation the T locked in: SPAWN: A, B. RIGHT: B, D. REVERSE: C, D.
  LEFT: A, C.
- Fewer than 3 filled corners: `NONE`. At least 3: `FULL` if both front corners are filled or
  `lastKickIndex == 4`, otherwise `MINI`.

### 16.2 What counts as the last action

`Game` keeps `lastActionWasRotation` and `lastKickIndex` for the active piece.

- A successful rotation sets `lastActionWasRotation = true` and `lastKickIndex` to the kick test
  that fit (0 to 4).
- Anything that changes the piece's position clears `lastActionWasRotation`: a successful move
  (single step or slide to the wall), any row of gravity or soft drop, and a hard drop with
  distance greater than 0. A move that is blocked, a hard drop with distance 0, soft drop being
  pressed or released, the lock timer running, and a failed rotation do not change it.
- A new piece (spawn or hold) starts with `lastActionWasRotation = false`.
- Both fields are part of `SavedGame` (`lastActionWasRotation`, `lastKickIndex`, defaulting to
  `false` and `0`).

### 16.3 Scoring

`Scoring.onLock(linesCleared, tSpin)`. For a T-spin the base below (times the level before the lock)
replaces the normal line-clear base. Combo points are added exactly as in section 12.

| Lines | 0 | 1 | 2 | 3 |
|---|---|---|---|---|
| FULL | 400 | 800 | 1200 | 1600 |
| MINI | 100 | 200 | 400 | 400 |

The table is `baseFor(lines, tSpin)`. A T cannot clear more than 3 lines (full) or 2 (mini), but
`onLock` must never crash a game in progress, so larger counts are clamped: FULL with more than 3
lines scores as FULL 3 and MINI with more than 2 as MINI 2. `lines`, `linesCleared` and the level
still count every row cleared. A FULL 4 therefore scores 1600 and a MINI 3 or 4 scores 400.

- Back-to-back: a T-spin that clears at least one line counts like a 4-line clear for the chain: it
  gets x3/2 on its base when the chain is active (`LockScore.backToBack` true), and it leaves the
  chain active. A T-spin with 0 lines scores its base (no x3/2) and does not touch the chain.
  A non-T-spin clear of 1 to 3 lines still breaks the chain.
- The combo counter is unchanged by T-spins: 0 lines resets it to -1, 1 or more lines increments it.
- A 0-line T-spin scores points but there is no `LinesCleared` event.
- `onLock` still requires `linesCleared` in 0..4, T-spin or not.

### 16.4 Game

In `lockActive()`, `TSpinDetector.detect` runs with the board before the lock. After `PieceLocked`
(and not on a lock-out, which returns before scoring), if the kind is not `NONE` the game emits
`TSpin(kind, rows.size)`, then the usual `LinesCleared`, `FullClear` and `LevelUp`. Points from a T-spin are in
`LinesCleared.points` when lines were cleared and only in the score otherwise.

## 17. Game modes

File: `GameMode.kt`. `GameConfig.mode` picks the rules of a game.

```kotlin
enum class GameMode { MARATHON, SPRINT, ZEN, CHEESE }
```

- **MARATHON** (default): the rules of sections 1 to 16. `sprintGoal` is ignored.
- **SPRINT**: clear `config.sprintGoal` lines (default 40) as fast as possible. `GameConfig` throws
  `IllegalArgumentException` for a `sprintGoal` below 1, in every mode.
  - The level never increases (`Scoring(levelLocked = true)`): gravity and point values stay at
    `startLevel`, and there is no `LevelUp` event.
  - `GameSnapshot.linesLeft` is `max(0, sprintGoal - lines)`, so a quad with 2 left gives 0. It is null
    in every mode without a goal.
  - When `lines >= sprintGoal` after a lock, the game ends with `GameOver(GOAL_REACHED)`, emitted
    after `PieceLocked`, `LinesCleared` and a `FullClear` (section 14.4). No new piece spawns. The result is
    `elapsedMs`, which does not advance after the game ends.
  - If the lock that reaches the goal would also top out, the goal wins: a lock-out is not
    reported (the lines are cleared and scored as usual), and no piece is spawned that could block out.
  - A top-out before the goal ends the game with `BLOCK_OUT` or `LOCK_OUT`, as in Marathon.
- **ZEN**: no goal and no game over. `sprintGoal` is ignored.
  - The level never increases, as in Sprint.
  - A Zen game never tops out. Wherever Marathon would end with `BLOCK_OUT` or `LOCK_OUT` (a normal
    spawn, a spawn caused by hold, a lock; a spawn only when all three positions of section 6 are blocked), the board becomes `Board.empty()`, `BoardReset` is emitted
    where `GameOver` would have been, and play continues in the same tick with a piece spawned at its
    spawn position. The status stays PLAYING.
  - The new piece starts like any spawned piece (gravity accumulator, lock delay, lock resets,
    `lowestY` and T-spin state are fresh). Held keys stay held, except soft drop when the reset
    comes from a lock (14.3), and the remaining inputs and time of the tick apply to it.
  - The reset is no full clear: no `FullClear` and no points. A clear that empties the board is one, as in every mode.
  - Score, lines, elapsed time, next queue, held piece and the counters of `stats` are kept. The combo
    ends (-1). Back-to-back is kept.
  - The reset itself does not touch the hold-used flag. Only a lock frees hold, as described for the
    two kinds of top-out below.
  - Block-out: the piece that did not fit is the one that spawns on the empty board. When hold caused
    it, the swap stands: that piece is active, the other is held, and hold stays used until the next
    lock.
  - Lock-out: the events are `PieceLocked`, `BoardReset`, `Spawned`. The locked piece is counted once
    and leaves with the board. No rows are cleared or counted, and there is no `TSpin` or
    `LinesCleared`, even if rows were full (hard drop and soft drop points stay). A Zen lock-out is a
    lock, so hold is available again afterwards, as after every lock.

- **CHEESE**: clear `config.cheeseGoal` junk rows (default 100), which come in from below. `GameConfig` throws
  `IllegalArgumentException` for a `cheeseGoal` below 1, in every mode. Section 17.1 has the rules.

### 17.1 CHEESE

Files: `JunkSupply.kt` (how many rows, which holes, the count), `JunkRows.kt` (junk on the board), `JunkState.kt`.

**Junk rows.** A junk row comes in as nine `Block.Junk` cells and one free cell, its hole. A row is a junk row
when it has a junk cell. Pieces fill only free cells, so that stays true when the hole is filled, until the row is
cleared, and the board alone tells it: nothing else is kept or saved for it. Junk blocks a piece, fills a row, and
counts as a filled corner for T-spins like any other block.

**How many.** `addJunk(clearedLines)` runs at the start with `false`, and after every lock that does not end the game,
after the clear and before the next piece:

```
left   = cheeseGoal - junk.cleared                  // on the board and to come: linesLeft
wanted = min(if (clearedLines) 4 else 9, left)
rows   = max(0, wanted - junk rows on the board)
if (rows > 0) { push in rows junk rows; emit JunkAdded(rows) }
```

`clearedLines` is true for any cleared row, also when it was a row of pieces only. So a combo digs down to 4
rows, and the last rows of the goal are followed by nothing. The numbers 9 and 4 are constants in
`JunkSupply`. A hold brings no junk.

**Holes.** They come from a generator of their own, `Rng(seed xor 0x6A756E6B20726F77)`, so the pieces of a seed are
those of every other mode. The rows come in one after another, each below the last. `p` is the column of the hole
in the row just above, which is the bottom row of the board for the first of them:

```
hole = no junk row above: nextInt(10)
       otherwise: c = nextInt(9); if (c < p) c else c + 1
```

So each row takes one number, every column but `p` is as likely, and two neighbours never have their hole in the
same column, also across two refills. The row above is always there in a real game: a clear leaves at least 3
junk rows while there are rows to come. Golden values, the first 14 holes in the order the rows come in:

| Seed | Holes |
|---|---|
| 42 | 5 1 3 7 6 3 2 5 0 9 5 3 0 3 |
| 7 | 8 2 6 2 1 5 6 1 5 4 5 6 1 5 |
| 0 | 7 3 7 6 8 4 8 2 6 3 8 1 6 5 |

**Coordinates.** `PieceLocked.cells` and `LinesCleared.rows` are heights on the board on which the piece locked,
before the clear and before the rise, as in every mode. `JunkAdded(rows)` then says that everything on the board
moved up by `rows`. `Spawned` and the snapshot are after the rise. The order in one lock is `PieceLocked`, `TSpin`,
`LinesCleared`, `FullClear`, `JunkAdded`, `Spawned` (or `GameOver(BLOCK_OUT)`). One `tick` can hold several locks, and
so several `JunkAdded`: each moves only the heights of the events before it. `restore` and `resume` emit none, only `start()`
and a lock do.

**Full clear.** In play only the lock that reaches the goal can be one, because before that at least one junk row is left
on the board. It gets its bonus and then ends the game.

**Count and end.** Only cleared junk rows count toward the goal. `snapshot.linesLeft` is the goal minus their number,
also before the start. `lines`, the score and `stats` count every row as usual. The level never rises, as in Sprint.
The lock that clears the last junk row ends the game with `GameOver(GOAL_REACHED)` after `LinesCleared`, with no
new junk and no new piece, and wins over a lock-out. Because neighbours have different holes and a hole has junk
beside it, a piece can reach only the top junk row: a lock clears at most one.

**Top-out.** As in Marathon, and without a result. Junk rises only while no piece is in play, so the rise can end the game
only by leaving no room for the next piece: `BLOCK_OUT`, after `JunkAdded`. A lock-out brings no junk and counts
nothing. Each piece starts afresh on the risen board (`lowestY`, lock delay, gravity, T-spin state).

**Top edge.** Cells pushed above row 39 are gone. A real game does not get there: a piece that does not lock out has no
cell above row 22, and the rise adds at most 9 rows to that.

Worked examples. The holes are written top row first.

| # | Situation | Lock | Then |
|---|---|---|---|
| C1 | seed 42, `start()` | | `JunkAdded(9)`, `Spawned(I)`; holes 5 1 3 7 6 3 2 5 0 in rows 8 to 0; `linesLeft` 100 |
| C2 | C1 | hard drop: the I lies on row 9 | no `JunkAdded`, 9 rows stay |
| C3 | 4 junk rows, 100 left | clears nothing, `PieceLocked` at y = 4 | `JunkAdded(5)`; the piece is at y = 9 |
| C4 | 4 junk rows, 100 left | clears the top one, `LinesCleared([3])` | `linesLeft` 99, `JunkAdded(1)`, 4 rows |
| C5 | 5 junk rows | clears the top one | no `JunkAdded`, 4 rows |
| C6 | 6 junk rows, a row of pieces above | clears the row of pieces only | `lines` + 1, `linesLeft` unchanged, no `JunkAdded` |
| C7 | 6 junk rows, three rows of pieces above | clears four rows, one of them junk | `lines` + 4, `linesLeft` - 1, no `JunkAdded` |
| C8 | 3 junk rows, 5 left | clears nothing | `JunkAdded(2)`, 5 rows |
| C9 | 2 junk rows, 2 left | clears the top one | no `JunkAdded`, 1 row, `linesLeft` 1 |
| C10 | 1 junk row, 1 left | clears it | `LinesCleared`, `GameOver(GOAL_REACHED)`, `linesLeft` 0 |
| C11 | 4 junk rows, a tower in column 4 up to y = 15 | clears nothing, the next piece is O | `JunkAdded(5)`, `GameOver(BLOCK_OUT)` |
| C12 | 1 junk row, 1 left, three rows of pieces above it | clears all four | `LinesCleared` with 800 + 2000 points, `FullClear`, `GameOver(GOAL_REACHED)` |

## 18. Not in v1

Replays are a separate issue and are not part of the engine described above.
