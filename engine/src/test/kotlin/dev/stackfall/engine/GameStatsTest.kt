package dev.stackfall.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Piece and clear counters (ENGINE.md section 14). Seed 42 deals I, O, J first. */
class GameStatsTest {

    private val moveRight = listOf(Input.MoveRightPressed, Input.MoveRightReleased)

    /** Turns the I piece upright, carries it to column 9 and drops it. */
    private val dropInColumnNine = listOf(Input.RotateCw) + List(4) { moveRight }.flatten() + Input.HardDrop

    private val drop = listOf(Input.HardDrop)

    /** [count] rows that lack only column 9, so the upright I clears exactly that many. */
    private fun rowsOpenOnTheRight(count: Int): Board = Board.fromText(List(count) { "#########." }.joinToString("\n"))

    private fun started(config: GameConfig = GameConfig(seed = 42), board: Board = Board.empty()): Game =
        Game(config, board).also { it.start() }

    @Test
    fun aNewGameStartsAtZero() {
        val game = Game(GameConfig(seed = 42))
        assertEquals(GameStats(0, 0, 0, 0, 0), game.snapshot().stats)
        assertEquals(GameStats(0, 0, 0, 0, 0), game.start().snapshot.stats)
    }

    @Test
    fun everyLockCountsOnePieceWhetherDroppedOrSettled() {
        val game = started()

        assertEquals(GameStats(pieces = 1), game.tick(0, drop).snapshot.stats)
        assertEquals(GameStats(pieces = 2), game.tick(0, listOf(Input.MoveLeftPressed) + drop).snapshot.stats)
        game.tick(0, listOf(Input.MoveLeftReleased))
        // The third piece falls and locks by itself.
        var events = emptyList<GameEvent>()
        while (events.none { it is GameEvent.PieceLocked }) events = game.tick(1).events
        assertEquals(GameStats(pieces = 3), game.snapshot().stats)
    }

    @Test
    fun holdingAPieceDoesNotCount() {
        val game = started()

        assertEquals(GameStats(), game.tick(0, listOf(Input.Hold)).snapshot.stats)
        assertEquals(GameStats(pieces = 1), game.tick(0, drop).snapshot.stats)
        assertEquals(GameStats(pieces = 1), game.tick(0, listOf(Input.Hold)).snapshot.stats)
    }

    @Test
    fun eachSizeOfClearHasItsOwnCounter() {
        val expected = listOf(
            GameStats(pieces = 1, singles = 1),
            GameStats(pieces = 1, doubles = 1),
            GameStats(pieces = 1, triples = 1),
            GameStats(pieces = 1, quads = 1),
        )
        for ((index, stats) in expected.withIndex()) {
            val game = started(board = rowsOpenOnTheRight(index + 1))

            val snapshot = game.tick(0, dropInColumnNine).snapshot

            assertEquals(stats, snapshot.stats)
            assertEquals(index + 1, snapshot.lines)
        }
    }

    @Test
    fun countersAccumulateOverAGame() {
        // O completes rows 4 and 5 (a double), then the held I clears the four rows below (a quad).
        val rows = List(2) { "####..####" } + List(4) { "#########." }
        val game = started(board = Board.fromText(rows.joinToString("\n")))

        game.tick(0, listOf(Input.Hold, Input.HardDrop, Input.Hold))
        val snapshot = game.tick(0, dropInColumnNine).snapshot

        assertEquals(GameStats(pieces = 2, doubles = 1, quads = 1), snapshot.stats)
        assertEquals(6, snapshot.lines)
    }

    @Test
    fun theLockThatReachesTheSprintGoalIsCounted() {
        val game = started(GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 4), rowsOpenOnTheRight(4))

        val result = game.tick(0, dropInColumnNine)

        assertEquals(GameEvent.GameOver(GameOverReason.GOAL_REACHED), result.events.last())
        assertEquals(GameStats(pieces = 1, quads = 1), result.snapshot.stats)
    }

    @Test
    fun aLockBeforeABlockOutCountsItsPieceAndClear() {
        // After the quad, the two blocks at rows 22 and 23 move down onto the spawn area.
        val rows = List(2) { "....##...." } + List(18) { ".........." } + List(4) { "#########." }
        val game = started(board = Board.fromText(rows.joinToString("\n")))

        val result = game.tick(0, dropInColumnNine)

        assertEquals(GameEvent.GameOver(GameOverReason.BLOCK_OUT), result.events.last())
        assertEquals(GameStats(pieces = 1, quads = 1), result.snapshot.stats)
    }

    /** A flat I resting above the visible area in the gap of row 20: dropping it locks out on a full row. */
    private fun aboutToLockOut(config: GameConfig): Game {
        val start = started(config)
        start.pause()
        val rows = List(19) { ".........." } + "###....###" + "###.#.####" + List(19) { ".........." }
        val saved = start.save().copy(
            boardText = rows.joinToString("\n"),
            active = ActivePiece(PieceType.I, Rotation.SPAWN, 3, 18),
            lowestY = 18,
        )
        return Game.restore(saved).also { it.resume() }
    }

    @Test
    fun aLockOutOnAFullRowCountsThePieceButNoClear() {
        val configs = listOf(
            GameConfig(seed = 42),
            GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 2),
        )
        for (config in configs) {
            val result = aboutToLockOut(config).tick(0, drop)

            assertEquals(GameEvent.GameOver(GameOverReason.LOCK_OUT), result.events.last())
            assertEquals(GameStats(pieces = 1), result.snapshot.stats)
            assertEquals(0, result.snapshot.lines)
        }
    }

    @Test
    fun aLockOutThatReachesTheGoalCountsItsClear() {
        val result = aboutToLockOut(GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 1)).tick(0, drop)

        assertEquals(GameEvent.GameOver(GameOverReason.GOAL_REACHED), result.events.last())
        assertEquals(GameStats(pieces = 1, singles = 1), result.snapshot.stats)
        assertEquals(1, result.snapshot.lines)
    }

    /** A T turned into its slot at the bottom left, under an overhang: dropping it is a full T-spin. */
    private fun aboutToTSpin(vararg slotRows: String): Game {
        val start = started()
        start.pause()
        val rows = List(37) { ".........." } + "#........." + slotRows
        val saved = start.save().copy(
            boardText = rows.joinToString("\n"),
            active = ActivePiece(PieceType.T, Rotation.REVERSE, 0, 0),
            lowestY = 0,
            lastActionWasRotation = true,
        )
        return Game.restore(saved).also { it.resume() }
    }

    @Test
    fun aTSpinWithLinesCountsLikeAnyOtherClear() {
        val result = aboutToTSpin("...#######", "#.########").tick(0, drop)

        assertTrue(GameEvent.TSpin(TSpinKind.FULL, 2) in result.events)
        assertEquals(GameStats(pieces = 1, doubles = 1), result.snapshot.stats)
        assertEquals(2, result.snapshot.lines)
    }

    @Test
    fun aTSpinWithoutLinesCountsOnlyItsPiece() {
        val result = aboutToTSpin("...######.", "#.#######.").tick(0, drop)

        assertTrue(GameEvent.TSpin(TSpinKind.FULL, 0) in result.events)
        assertEquals(GameStats(pieces = 1), result.snapshot.stats)
        assertEquals(0, result.snapshot.lines)
    }

    @Test
    fun aRestoredGameKeepsItsCountersAndCountsOnLikeTheOriginal() {
        val rows = List(2) { "####..####" } + List(4) { "#########." }
        val original = started(board = Board.fromText(rows.joinToString("\n")))
        original.tick(0, listOf(Input.Hold, Input.HardDrop, Input.Hold))
        original.pause()

        val restored = Game.restore(original.save())

        assertEquals(GameStats(pieces = 1, doubles = 1), restored.snapshot().stats)
        original.resume()
        restored.resume()
        val expected = original.tick(0, dropInColumnNine)
        val actual = restored.tick(0, dropInColumnNine)
        assertEquals(GameStats(pieces = 2, doubles = 1, quads = 1), actual.snapshot.stats)
        assertEquals(expected, actual)
        assertTrue(actual.events.any { it is GameEvent.LinesCleared })
    }
}
