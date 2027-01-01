package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * CHEESE mode (ENGINE.md section 17): the worked examples of the spec. Seed 42 deals I, O, J first, and its
 * holes are 5 1 3 7 6 3 2 5 0. In a game from [cheeseGame] the next numbers of the hole generator are
 * 8 1 2 6 6, so below a row with its hole in column 0 come holes 9 1 3 7 6.
 */
class CheeseTest {

    private fun junkRow(hole: Int): String = ".".padStart(hole + 1, 'X').padEnd(Board.WIDTH, 'X')

    private fun junkRows(vararg holes: Int): List<String> = holes.map { junkRow(it) }

    private fun config(goal: Int = 100) = GameConfig(seed = 42, mode = GameMode.CHEESE, cheeseGoal = goal)

    /**
     * A PLAYING game with exactly [rows] on the board, [cleared] junk rows cleared, and the hole generator
     * at its start.
     */
    private fun cheeseGame(
        rows: List<String>,
        cleared: Int = 0,
        active: ActivePiece = Spawner.spawn(PieceType.I),
        change: (SavedGame) -> SavedGame = { it },
    ): Game {
        val start = Game(config()).also { it.start() }.save()
        val saved = start.copy(
            boardText = rows.joinToString("\n"),
            active = active,
            lowestY = active.y,
            junk = JunkState(cleared, rngState = 7671158946680434525L),
        )
        return Game.restore(change(saved)).also { it.resume() }
    }

    private fun boardOf(rows: List<String>): Board = Board.fromText(rows.joinToString("\n"))

    private fun assertBoard(rows: List<String>, game: Game) = assertEquals(boardOf(rows), game.snapshot().board)

    private fun List<GameEvent>.fromLock(): List<GameEvent> = dropWhile { it !is GameEvent.PieceLocked }

    private fun cells(vararg cells: Pair<Int, Int>): List<Cell> = cells.map { Cell(it.first, it.second) }

    @Test
    fun aGameStartsOnNineJunkRows() {
        val game = Game(config())
        val ready = game.snapshot()
        assertEquals(Board.empty(), ready.board)
        assertEquals(100, ready.linesLeft)

        val start = game.start()

        assertEquals(listOf(GameEvent.JunkAdded(9), GameEvent.Spawned(PieceType.I)), start.events)
        assertBoard(junkRows(5, 1, 3, 7, 6, 3, 2, 5, 0), game)
        assertEquals(100, start.snapshot.linesLeft)
        assertEquals(0, start.snapshot.lines)
        assertEquals(GameMode.CHEESE, start.snapshot.mode)
        // The flat I rests on the top row, y = 8.
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 3, 7), start.snapshot.ghost)
    }

    @Test
    fun aSmallGoalStartsWithFewerRows() {
        for ((goal, rows) in listOf(1 to 1, 8 to 8, 9 to 9, 10 to 9)) {
            val start = Game(config(goal)).start()

            assertEquals(GameEvent.JunkAdded(rows), start.events.first(), "goal $goal")
            assertEquals(rows, start.snapshot.board.junkRowCount(), "goal $goal")
            assertEquals(goal, start.snapshot.linesLeft)
        }
    }

    @Test
    fun theJunkDoesNotChangeThePiecesOfASeed() {
        for (seed in 1L..20L) {
            val marathon = Game(GameConfig(seed = seed)).also { it.start() }.save()
            val cheese = Game(GameConfig(seed = seed, mode = GameMode.CHEESE)).also { it.start() }.save()

            assertEquals(marathon.active, cheese.active)
            assertEquals(marathon.preview, cheese.preview)
            assertEquals(marathon.bagRemaining, cheese.bagRemaining)
            assertEquals(marathon.rngState, cheese.rngState)
        }
    }

    @Test
    fun aFullStockOfJunkGetsNoNewRows() {
        val game = Game(config()).also { it.start() }

        val events = game.tick(0, listOf(Input.HardDrop)).events

        assertEquals(
            listOf(
                GameEvent.HardDropped(10),
                GameEvent.PieceLocked(PieceType.I, cells(3 to 9, 4 to 9, 5 to 9, 6 to 9)),
                GameEvent.Spawned(PieceType.O),
            ),
            events,
        )
        assertBoard(listOf("...IIII...") + junkRows(5, 1, 3, 7, 6, 3, 2, 5, 0), game)
    }

    @Test
    fun aLockWithoutAClearFillsTheJunkUpToNineAndPushesEverythingUp() {
        val game = cheeseGame(junkRows(2, 7, 4, 0))

        val result = game.tick(0, listOf(Input.HardDrop))

        // The piece is reported where it locked, five rows below where it is now.
        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.I, cells(3 to 4, 4 to 4, 5 to 4, 6 to 4)),
                GameEvent.JunkAdded(5),
                GameEvent.Spawned(PieceType.O),
            ),
            result.events.fromLock(),
        )
        assertBoard(listOf("...IIII...") + junkRows(2, 7, 4, 0) + junkRows(9, 1, 3, 7, 6), game)
        assertEquals(100, result.snapshot.linesLeft)
        // The next piece starts afresh, and its ghost lies on the risen stack (the I is at y = 9).
        assertEquals(Spawner.spawn(PieceType.O), result.snapshot.active)
        assertEquals(ActivePiece(PieceType.O, Rotation.SPAWN, 4, 10), result.snapshot.ghost)
        val saved = game.save()
        assertEquals(18, saved.lowestY)
        assertEquals(0, saved.lockResets)
        assertEquals(0, saved.lockTimerMs)
        assertEquals(0.0, saved.gravityAccumulator)
    }

    @Test
    fun aClearedJunkRowCountsAndTheJunkIsFilledUpToFourOnly() {
        val game = cheeseGame(junkRows(9, 7, 4, 0))

        val result = game.tick(0, quadKeys)

        // The cleared row is reported where it was before the clear and before the rise.
        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.I, cells(9 to 3, 9 to 4, 9 to 5, 9 to 6)),
                GameEvent.LinesCleared(listOf(3), points = 100, combo = 0, backToBack = false),
                GameEvent.JunkAdded(1),
                GameEvent.Spawned(PieceType.O),
            ),
            result.events.fromLock(),
        )
        assertBoard(List(3) { ".........I" } + junkRows(7, 4, 0, 9), game)
        assertEquals(99, result.snapshot.linesLeft)
        assertEquals(1, result.snapshot.lines)
        assertEquals(GameStats(pieces = 1, singles = 1), result.snapshot.stats)
    }

    @Test
    fun aClearThatLeavesFourJunkRowsBringsNone() {
        val game = cheeseGame(junkRows(9, 7, 4, 0, 2))

        val events = game.tick(0, quadKeys).events

        assertTrue(events.none { it is GameEvent.JunkAdded })
        assertBoard(List(3) { ".........I" } + junkRows(7, 4, 0, 2), game)
    }

    @Test
    fun aClearedRowOfPiecesDoesNotCountButIsAClearForTheRefill() {
        val game = cheeseGame(listOf("#########.") + junkRows(0, 7, 4, 0, 2, 5))

        val result = game.tick(0, quadKeys)

        assertEquals(listOf(6), result.events.filterIsInstance<GameEvent.LinesCleared>().single().rows)
        assertTrue(result.events.none { it is GameEvent.JunkAdded })
        assertEquals(1, result.snapshot.lines)
        assertEquals(100, result.snapshot.linesLeft)
        assertBoard(List(3) { ".........I" } + junkRows(0, 7, 4, 0, 2, 5), game)
    }

    @Test
    fun ofAMixedClearOnlyTheJunkRowCounts() {
        val game = cheeseGame(rowsOpenOnTheRight(3) + junkRows(9, 7, 4, 0, 2, 5))

        val result = game.tick(0, quadKeys)

        assertEquals(
            GameEvent.LinesCleared(listOf(5, 6, 7, 8), points = 800, combo = 0, backToBack = false),
            result.events.filterIsInstance<GameEvent.LinesCleared>().single(),
        )
        assertEquals(4, result.snapshot.lines)
        assertEquals(99, result.snapshot.linesLeft)
        assertBoard(junkRows(7, 4, 0, 2, 5), game)
    }

    @Test
    fun noMoreRowsComeInThanAreLeftOfTheGoal() {
        val some = cheeseGame(junkRows(2, 7, 0), cleared = 95)
        assertEquals(listOf(GameEvent.JunkAdded(2)), some.tick(0, listOf(Input.HardDrop)).events.filterIsInstance<GameEvent.JunkAdded>())
        assertBoard(listOf("...IIII...") + junkRows(2, 7, 0, 9, 1), some)

        val none = cheeseGame(junkRows(2, 7, 0), cleared = 97)
        assertTrue(none.tick(0, listOf(Input.HardDrop)).events.none { it is GameEvent.JunkAdded })
        assertBoard(listOf("...IIII...") + junkRows(2, 7, 0), none)
    }

    @Test
    fun theLastRowsAreFollowedByNothing() {
        val game = cheeseGame(junkRows(9, 4), cleared = 98)

        val result = game.tick(0, quadKeys)

        assertTrue(result.events.none { it is GameEvent.JunkAdded })
        assertEquals(GameEvent.Spawned(PieceType.O), result.events.last())
        assertEquals(1, result.snapshot.linesLeft)
        assertBoard(List(3) { ".........I" } + junkRow(4), game)
    }

    @Test
    fun theLastJunkRowEndsTheGame() {
        val game = cheeseGame(junkRows(9), cleared = 99)
        val before = game.snapshot()

        val result = game.tick(0, quadKeys)

        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.I, cells(9 to 0, 9 to 1, 9 to 2, 9 to 3)),
                GameEvent.LinesCleared(listOf(0), points = 100, combo = 0, backToBack = false),
                GameEvent.GameOver(GameOverReason.GOAL_REACHED),
            ),
            result.events.fromLock(),
        )
        assertEquals(
            before.copy(
                status = GameStatus.GAME_OVER,
                board = boardOf(List(3) { ".........I" }),
                active = null,
                ghost = null,
                // 17 rows of hard drop and a single.
                score = before.score + 134,
                lines = 1,
                combo = 0,
                stats = GameStats(pieces = 1, singles = 1),
                gameOverReason = GameOverReason.GOAL_REACHED,
                linesLeft = 0,
            ),
            result.snapshot,
        )
    }

    @Test
    fun aFullClearThatTakesTheLastJunkRowIsPaidAndEndsTheGame() {
        val game = cheeseGame(rowsOpenOnTheRight(3) + junkRows(9), cleared = 99)

        val result = game.tick(0, quadKeys)

        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.I, cells(9 to 0, 9 to 1, 9 to 2, 9 to 3)),
                GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 2800, combo = 0, backToBack = false),
                GameEvent.FullClear,
                GameEvent.GameOver(GameOverReason.GOAL_REACHED),
            ),
            result.events.fromLock(),
        )
        assertEquals(Board.empty(), result.snapshot.board)
    }

    /** Only a game put together like this one gets there: in play, junk stays on the board until the last row. */
    @Test
    fun aFullClearIsReportedBeforeNewJunkComesIn() {
        val game = cheeseGame(rowsOpenOnTheRight(4), cleared = 90)

        val events = game.tick(0, quadKeys).events.fromLock()

        assertEquals(
            listOf(
                GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 2800, combo = 0, backToBack = false),
                GameEvent.FullClear,
                GameEvent.JunkAdded(4),
                GameEvent.Spawned(PieceType.O),
            ),
            events.drop(1),
        )
    }

    @Test
    fun rowsOfPiecesDoNotReachTheGoal() {
        val game = cheeseGame(rowsOpenOnTheRight(4) + junkRow(0), cleared = 99)

        val result = game.tick(0, quadKeys)

        assertEquals(GameStatus.PLAYING, result.snapshot.status)
        assertEquals(4, result.snapshot.lines)
        assertEquals(1, result.snapshot.linesLeft)
    }

    /** A flat I about to fill junk row 20, above the visible area, over the row [below]. Real junk is never so high. */
    private fun aboutToLockOutOnJunk(cleared: Int, below: String): Game {
        val rows = listOf("XXX....XXX", below) + List(19) { ".........." }
        return cheeseGame(rows, cleared, ActivePiece(PieceType.I, Rotation.SPAWN, 3, 18))
    }

    @Test
    fun theGoalWinsOverALockOut() {
        // The row below is not junk, as only one junk row is left.
        val game = aboutToLockOutOnJunk(cleared = 99, below = "###.#.####")

        val events = game.tick(0, listOf(Input.HardDrop)).events

        assertEquals(GameEvent.LinesCleared(listOf(20), points = 100, combo = 0, backToBack = false), events[2])
        assertEquals(GameEvent.GameOver(GameOverReason.GOAL_REACHED), events.last())
        assertEquals(0, game.snapshot().linesLeft)
    }

    @Test
    fun aLockOutShortOfTheGoalCountsNothingAndBringsNoJunk() {
        val game = aboutToLockOutOnJunk(cleared = 0, below = "XXX.X.XXXX")

        val events = game.tick(0, listOf(Input.HardDrop)).events

        assertEquals(
            listOf(
                GameEvent.HardDropped(0),
                GameEvent.PieceLocked(PieceType.I, cells(3 to 20, 4 to 20, 5 to 20, 6 to 20)),
                GameEvent.GameOver(GameOverReason.LOCK_OUT),
            ),
            events,
        )
        assertEquals(100, game.snapshot().linesLeft)
        assertEquals(0, game.snapshot().lines)
    }

    /** Four junk rows, a tower in column 4 up to [top], and a flat I resting beside it. */
    private fun towerGame(top: Int): Game = cheeseGame(
        List(top - 3) { "....#....." } + junkRows(2, 7, 4, 0),
        active = ActivePiece(PieceType.I, Rotation.SPAWN, 5, 2),
    )

    @Test
    fun theGameEndsWhenTheRisingRowsLeaveNoRoomForTheNextPiece() {
        // Five rows come in: the tower goes from y = 15 to y = 20, which covers all three positions of the O.
        val events = towerGame(top = 15).tick(0, listOf(Input.HardDrop)).events

        assertEquals(
            listOf(
                GameEvent.HardDropped(0),
                GameEvent.PieceLocked(PieceType.I, cells(5 to 4, 6 to 4, 7 to 4, 8 to 4)),
                GameEvent.JunkAdded(5),
                GameEvent.GameOver(GameOverReason.BLOCK_OUT),
            ),
            events,
        )
    }

    @Test
    fun aStackThatRisesOntoTheSpawnRaisesTheNextPiece() {
        val result = towerGame(top = 13).tick(0, listOf(Input.HardDrop))

        assertEquals(listOf(GameEvent.JunkAdded(5), GameEvent.Spawned(PieceType.O)), result.events.takeLast(2))
        assertEquals(Spawner.spawn(PieceType.O).moved(0, 1), result.snapshot.active)
    }

    @Test
    fun aStackThatRisesToJustBelowTheSpawnDoesNotEndTheGame() {
        val events = towerGame(top = 12).tick(0, listOf(Input.HardDrop)).events

        assertEquals(listOf(GameEvent.JunkAdded(5), GameEvent.Spawned(PieceType.O)), events.takeLast(2))
    }

    @Test
    fun holdingBringsNoJunk() {
        val game = cheeseGame(junkRows(2, 7, 4, 0))

        val events = game.tick(0, listOf(Input.Hold)).events

        assertEquals(listOf(GameEvent.Held(PieceType.I), GameEvent.Spawned(PieceType.O)), events)
        assertBoard(junkRows(2, 7, 4, 0), game)
    }

    @Test
    fun aHeldPieceThatNoLongerFitsEndsTheGame() {
        // The blocks at (3, 19) to (3, 21) leave room for the O, but not for the I that comes back from hold.
        val rows = List(3) { "...#......" } + List(10) { ".........." } + junkRows(5, 1, 3, 7, 6, 3, 2, 5, 0)
        val game = cheeseGame(rows, active = Spawner.spawn(PieceType.O)) { it.copy(hold = PieceType.I) }

        val events = game.tick(0, listOf(Input.Hold)).events

        assertEquals(listOf(GameEvent.Held(PieceType.O), GameEvent.GameOver(GameOverReason.BLOCK_OUT)), events)
    }

    @Test
    fun rowsPushedOverTheTopEdgeAreGoneAndPlayGoesOn() {
        val rows = listOf("#.........", ".#........") + List(34) { ".........." } + junkRows(2, 7, 4, 0)
        assertEquals(Board.HEIGHT, rows.size)
        val game = cheeseGame(rows)

        val result = game.tick(0, listOf(Input.HardDrop))

        assertEquals(listOf(GameEvent.JunkAdded(5), GameEvent.Spawned(PieceType.O)), result.events.takeLast(2))
        assertBoard(listOf("...IIII...") + junkRows(2, 7, 4, 0, 9, 1, 3, 7, 6), game)
        assertEquals(100, result.snapshot.linesLeft)
    }

    @Test
    fun aTSpinAgainstJunkIsReportedBeforeTheClearAndTheRise() {
        // The T points down into the hole of the top junk row. Both its front corners are junk.
        val rows = listOf("#.........", "..........") + junkRows(1, 7, 4, 0)
        val game = cheeseGame(rows, active = ActivePiece(PieceType.T, Rotation.REVERSE, 0, 3)) {
            it.copy(lastActionWasRotation = true)
        }

        val events = game.tick(0, listOf(Input.HardDrop)).events

        assertEquals(
            listOf(
                GameEvent.HardDropped(0),
                GameEvent.PieceLocked(PieceType.T, cells(1 to 3, 0 to 4, 1 to 4, 2 to 4)),
                GameEvent.TSpin(TSpinKind.FULL, 1),
                GameEvent.LinesCleared(listOf(3), points = 800, combo = 0, backToBack = false),
                GameEvent.JunkAdded(1),
                GameEvent.Spawned(PieceType.O),
            ),
            events,
        )
        assertEquals(false, game.save().lastActionWasRotation)
    }

    @Test
    fun theLevelNeverRises() {
        val game = cheeseGame(rowsOpenOnTheRight(3) + junkRows(9, 7, 4, 0, 2)) { it.copy(lines = 9) }

        val result = game.tick(0, quadKeys)

        assertEquals(13, result.snapshot.lines)
        assertEquals(1, result.snapshot.level)
        assertTrue(result.events.none { it is GameEvent.LevelUp })
    }

    @Test
    fun theOtherModesGetNoJunk() {
        for (mode in GameMode.entries - GameMode.CHEESE) {
            val game = Game(GameConfig(seed = 42, mode = mode))

            val events = game.start().events + game.tick(0, listOf(Input.HardDrop)).events

            assertTrue(events.none { it is GameEvent.JunkAdded }, "$mode")
            assertEquals(0, game.snapshot().board.junkRowCount(), "$mode")
            assertNull(game.save().junk, "$mode")
        }
    }

    @Test
    fun theGoalIsAHundredByDefaultAndAtLeastOne() {
        assertEquals(100, GameConfig(seed = 1).cheeseGoal)
        for (mode in listOf(GameMode.MARATHON, GameMode.CHEESE)) {
            for (goal in listOf(0, -3)) {
                val error = assertFailsWith<IllegalArgumentException> { GameConfig(seed = 1, mode = mode, cheeseGoal = goal) }
                assertEquals("cheeseGoal must be at least 1, was $goal", error.message)
            }
        }
    }
}
