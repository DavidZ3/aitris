package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Clears that leave the board empty, played through [Game] (ENGINE.md sections 12 and 14.4). Seed 42 deals I, O
 * first. The goal of a Sprint or a Cheese game reached by a full clear is in [SprintTest] and [CheeseTest].
 */
class FullClearTest {

    private val quadWell = rowsOpenOnTheRight(4)

    /** A PLAYING game on [rows], with [change] made to the saved state. */
    private fun gameOn(
        rows: List<String>,
        config: GameConfig = GameConfig(seed = 42),
        change: (SavedGame) -> SavedGame = { it },
    ): Game {
        val start = Game(config).also { it.start() }.save()
        return Game.restore(change(start.copy(boardText = rows.joinToString("\n")))).also { it.resume() }
    }

    /** The events of the lock after [GameEvent.PieceLocked]. */
    private fun TickResult.afterLock(): List<GameEvent> = events.dropWhile { it !is GameEvent.PieceLocked }.drop(1)

    /** A T that has just been rotated, at [piece]. */
    private fun SavedGame.withRotated(piece: ActivePiece): SavedGame =
        copy(active = piece, lowestY = piece.y, lastActionWasRotation = true)

    @Test
    fun aQuadThatEmptiesTheBoardIsReportedAfterTheClearAndBeforeTheLevel() {
        val result = gameOn(quadWell) { it.copy(lines = 8) }.tick(0, quadKeys)

        assertEquals(
            listOf(
                GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 2800, combo = 0, backToBack = false),
                GameEvent.FullClear,
                GameEvent.LevelUp(2),
                GameEvent.Spawned(PieceType.O),
            ),
            result.afterLock(),
        )
        // 17 rows of hard drop.
        assertEquals(34L + 2800L, result.snapshot.score)
        assertEquals(Board.empty(), result.snapshot.board)
    }

    @Test
    fun aBackToBackQuadThatEmptiesTheBoardPaysFortyFourHundred() {
        val cleared = gameOn(quadWell) { it.copy(backToBack = true) }.tick(0, quadKeys).afterLock()
        val quad = GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 4400, combo = 0, backToBack = true)
        assertEquals(quad, cleared[0])
        assertEquals(GameEvent.FullClear, cleared[1])
    }

    @Test
    fun oneBlockLeftAnywhereIsNoFullClear() {
        // In the top left corner of what is visible, and in the top row of the hidden part.
        for (emptyRows in listOf(15, 35)) {
            val rows = listOf("#.........") + List(emptyRows) { ".........." } + quadWell
            val result = gameOn(rows).tick(0, quadKeys)
            assertEquals(
                listOf(
                    GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 800, combo = 0, backToBack = false),
                    GameEvent.Spawned(PieceType.O),
                ),
                result.afterLock(),
                "$emptyRows empty rows",
            )
        }
    }

    @Test
    fun aTSpinDoubleThatEmptiesTheBoardIsReportedAsBoth() {
        fun play(backToBack: Boolean) = gameOn(listOf("##.#######", "#...######")) {
            it.withRotated(ActivePiece(PieceType.T, Rotation.SPAWN, 1, -1)).copy(backToBack = backToBack)
        }.tick(0, listOf(Input.HardDrop)).afterLock()

        for ((backToBack, points) in listOf(false to 2400, true to 3000)) {
            assertEquals(
                listOf(
                    GameEvent.TSpin(TSpinKind.FULL, 2),
                    GameEvent.LinesCleared(listOf(0, 1), points, combo = 0, backToBack),
                    GameEvent.FullClear,
                    GameEvent.Spawned(PieceType.O),
                ),
                play(backToBack),
            )
        }
    }

    @Test
    fun aTSpinTripleCanEmptyTheBoard() {
        val game = gameOn(listOf(".#########", "..########", ".#########")) {
            it.withRotated(ActivePiece(PieceType.T, Rotation.RIGHT, -1, 0))
        }

        val events = game.tick(0, listOf(Input.HardDrop)).afterLock()

        assertEquals(GameEvent.TSpin(TSpinKind.FULL, 3), events[0])
        assertEquals(GameEvent.LinesCleared(listOf(0, 1, 2), points = 3400, combo = 0, backToBack = false), events[1])
        assertEquals(GameEvent.FullClear, events[2])
    }

    @Test
    fun theComboGoesOnThroughAFullClear() {
        val game = gameOn(listOf("###....###")) { it.copy(combo = 2) }

        val result = game.tick(0, listOf(Input.HardDrop))

        val single = GameEvent.LinesCleared(listOf(0), points = 1050, combo = 3, backToBack = false)
        assertEquals(single, result.afterLock()[0])
        assertEquals(3, result.snapshot.combo)
    }

    @Test
    fun theBonusIsTimesTheLevelInEveryMode() {
        for (mode in listOf(GameMode.MARATHON, GameMode.SPRINT, GameMode.ZEN)) {
            val config = GameConfig(seed = 42, startLevel = 3, mode = mode)
            val events = gameOn(listOf("###....###"), config).tick(0, listOf(Input.HardDrop)).afterLock()
            assertEquals(
                listOf(
                    GameEvent.LinesCleared(listOf(0), points = 2700, combo = 0, backToBack = false),
                    GameEvent.FullClear,
                    GameEvent.Spawned(PieceType.O),
                ),
                events,
                "$mode",
            )
        }
    }

    @Test
    fun aZenBoardEmptiedAtTheTopIsNoFullClear() {
        val game = aboutToLockOutOnFullRow(GameConfig(seed = 42, mode = GameMode.ZEN))

        val result = game.tick(0, listOf(Input.HardDrop))

        assertEquals(listOf(GameEvent.BoardReset, GameEvent.Spawned(PieceType.O)), result.afterLock())
        assertEquals(0L, result.snapshot.score)
    }

    @Test
    fun theFirstPieceOnAnEmptyBoardIsNoFullClear() {
        val result = startedGame().tick(0, listOf(Input.HardDrop))
        assertEquals(listOf<GameEvent>(GameEvent.Spawned(PieceType.O)), result.afterLock())
    }

    @Test
    fun aGameSavedBeforeAndAfterAFullClearPlaysOnAsIfItHadNotBeen() {
        val original = gameOn(quadWell) { it.copy(score = 5000, backToBack = true, combo = 1) }
        fun saved() = Game.restore(original.also { it.pause() }.save()).also { it.resume() }.also { original.resume() }
        val before = saved()

        val result = original.tick(0, quadKeys)

        assertEquals(result, before.tick(0, quadKeys))
        assertTrue(GameEvent.FullClear in result.events)
        assertEquals(5000L + 34 + 1200 + 2 * 50 + 3200, result.snapshot.score)
        val after = saved()
        assertEquals(original.save(), after.save())
        assertEquals(original.tick(0, listOf(Input.HardDrop)), after.tick(0, listOf(Input.HardDrop)))
    }
}
