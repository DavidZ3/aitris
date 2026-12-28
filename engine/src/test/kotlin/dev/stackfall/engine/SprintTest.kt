package dev.stackfall.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sprint mode (ENGINE.md section 17). Seed 42 deals I, O, J first. */
class SprintTest {

    private val moveRight = listOf(Input.MoveRightPressed, Input.MoveRightReleased)

    /** Turns the I piece upright and carries it to column 9. */
    private val aimAtColumnNine = listOf(Input.RotateCw) + List(4) { moveRight }.flatten()

    private val quadKeys = aimAtColumnNine + Input.HardDrop

    /** The bottom four rows lack only column 9. */
    private val quadBoard = Board.fromText(List(4) { "#########." }.joinToString("\n"))

    /** Two rows that the O piece completes, on top of the four rows of [quadBoard]. */
    private val doubleThenQuadBoard = Board.fromText(
        (List(2) { "####..####" } + List(4) { "#########." }).joinToString("\n"),
    )

    private fun sprint(goal: Int, board: Board = quadBoard, startLevel: Int = 1): Game {
        val config = GameConfig(seed = 42, startLevel = startLevel, mode = GameMode.SPRINT, sprintGoal = goal)
        return Game(config, board).also { it.start() }
    }

    /** Holds the I, drops the O into rows 4 and 5 (a double), and takes the I back. */
    private fun clearTheDouble(game: Game): List<GameEvent> =
        game.tick(0, listOf(Input.Hold, Input.HardDrop, Input.Hold)).events

    private fun assertEnded(game: Game, events: List<GameEvent>, reason: GameOverReason) {
        assertEquals(GameEvent.GameOver(reason), events.last())
        assertEquals(1, events.count { it is GameEvent.GameOver })
        val snapshot = game.snapshot()
        assertEquals(GameStatus.GAME_OVER, snapshot.status)
        assertNull(snapshot.active)
        assertNull(snapshot.ghost)
    }

    @Test
    fun aQuadThatReachesTheGoalEndsTheGameAfterLinesCleared() {
        val game = sprint(goal = 4)

        val before = game.snapshot()
        val result = game.tick(0, quadKeys)

        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(9, 0), Cell(9, 1), Cell(9, 2), Cell(9, 3))),
                GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 800, combo = 0, backToBack = false),
                GameEvent.GameOver(GameOverReason.GOAL_REACHED),
            ),
            result.events.takeLast(3),
        )
        assertTrue(result.events.none { it is GameEvent.Spawned })
        assertEnded(game, result.events, GameOverReason.GOAL_REACHED)
        // The preview, hold slot, level and time are as before the lock: no piece was taken from the queue.
        assertEquals(
            before.copy(
                status = GameStatus.GAME_OVER,
                board = Board.empty(),
                active = null,
                ghost = null,
                score = 834,
                lines = 4,
                combo = 0,
                backToBack = true,
                stats = GameStats(pieces = 1, quads = 1),
            ),
            result.snapshot,
        )
    }

    @Test
    fun theGoalLockMakesHoldAvailableAgainAndTakesNoPiece() {
        val game = sprint(goal = 1, board = Board.fromText("####..####\n####..####"))
        val held = game.tick(0, listOf(Input.Hold)).snapshot
        assertFalse(held.holdAvailable)

        val result = game.tick(0, listOf(Input.HardDrop))

        assertEnded(game, result.events, GameOverReason.GOAL_REACHED)
        assertTrue(result.snapshot.holdAvailable)
        assertEquals(PieceType.I, result.snapshot.hold)
        assertEquals(held.next, result.snapshot.next)
    }

    @Test
    fun aTSpinThatReachesTheGoalIsReportedBeforeTheGameEnds() {
        val start = sprint(goal = 2)
        start.pause()
        // A full T-spin double: the T points down in its slot under the overhang at (0, 2).
        val rows = List(37) { ".........." } + "#........." + "...#######" + "#.########"
        val saved = start.save().copy(
            boardText = rows.joinToString("\n"),
            active = ActivePiece(PieceType.T, Rotation.REVERSE, 0, 0),
            lowestY = 0,
            lastActionWasRotation = true,
        )
        val game = Game.restore(saved).also { it.resume() }

        val events = game.tick(0, listOf(Input.HardDrop)).events

        assertEquals(
            listOf(
                GameEvent.TSpin(TSpinKind.FULL, 2),
                GameEvent.LinesCleared(listOf(0, 1), points = 1200, combo = 0, backToBack = false),
                GameEvent.GameOver(GameOverReason.GOAL_REACHED),
            ),
            events.takeLast(3),
        )
    }

    @Test
    fun clearingMoreLinesThanTheGoalNeedsEndsTheGame() {
        val game = sprint(goal = 2)

        val events = game.tick(0, quadKeys).events

        assertEnded(game, events, GameOverReason.GOAL_REACHED)
        assertEquals(4, game.snapshot().lines)
    }

    @Test
    fun oneLineShortOfTheGoalKeepsPlaying() {
        val game = sprint(goal = 5)

        val events = game.tick(0, quadKeys).events

        assertEquals(GameEvent.Spawned(PieceType.O), events.last())
        assertTrue(events.none { it is GameEvent.GameOver })
        assertEquals(GameStatus.PLAYING, game.status)
    }

    @Test
    fun theGoalCountsTheLinesOfEveryLock() {
        val game = sprint(goal = 6, board = doubleThenQuadBoard)
        val first = clearTheDouble(game)
        assertTrue(first.none { it is GameEvent.GameOver })
        assertEquals(2, game.snapshot().lines)

        val events = game.tick(0, quadKeys).events

        assertEnded(game, events, GameOverReason.GOAL_REACHED)
        assertEquals(6, game.snapshot().lines)
    }

    @Test
    fun aMarathonGameIgnoresTheSprintGoal() {
        val game = Game(GameConfig(seed = 42, sprintGoal = 4), quadBoard)
        game.start()

        val events = game.tick(0, quadKeys).events

        assertEquals(GameEvent.Spawned(PieceType.O), events.last())
        assertEquals(GameStatus.PLAYING, game.status)
    }

    @Test
    fun aLockedScoringLevelNeverRises() {
        val scoring = Scoring(startLevel = 1, levelLocked = true)

        val results = List(3) { scoring.onLock(4) }

        assertEquals(12, scoring.lines)
        assertEquals(1, scoring.level)
        assertTrue(results.none { it.levelUp })
    }

    @Test
    fun aLockedScoringKeepsAHigherStartLevelAndScoresWithIt() {
        val scoring = Scoring(startLevel = 3, levelLocked = true)

        repeat(3) { scoring.onLock(4) }

        assertTrue(scoring.levelLocked)
        assertEquals(3, scoring.level)
        // 800 x 3, then twice 1200 x 3 back-to-back with combo bonuses of 150 and 300.
        assertEquals(2400L + 3750L + 3900L, scoring.score)
        assertFalse(Scoring().levelLocked)
    }

    @Test
    fun aLevelUpNeverHappensInSprintEvenAcrossALevelBoundary() {
        val game = sprint(goal = 40, board = doubleThenQuadBoard, startLevel = 3)
        val saved = game.apply { pause() }.save()
        val restored = Game.restore(saved.copy(lines = 19))
        restored.resume()

        val events = clearTheDouble(restored)

        assertEquals(21, restored.snapshot().lines)
        assertEquals(3, restored.snapshot().level)
        // The double scores 300 times the start level.
        assertEquals(listOf(900), events.filterIsInstance<GameEvent.LinesCleared>().map { it.points })
        assertTrue(events.none { it is GameEvent.LevelUp })
        // Level 3 gravity is 617.8 ms per row; level 5, which 21 lines would give, is 355 ms.
        val y = restored.snapshot().active!!.y
        assertEquals(y, restored.tick(617).snapshot.active?.y)
        assertEquals(y - 1, restored.tick(1).snapshot.active?.y)
    }

    @Test
    fun theSpawnThatWouldBlockOutDoesNotHappenOnceTheGoalIsReached() {
        // After the quad, the two blocks at rows 22 and 23 sit where the O spawns (rows 18 and 19).
        val rows = List(2) { "....##...." } + List(18) { ".........." } + List(4) { "#########." }
        val board = Board.fromText(rows.joinToString("\n"))

        val short = sprint(goal = 5, board = board)
        assertEnded(short, short.tick(0, quadKeys).events, GameOverReason.BLOCK_OUT)

        val game = sprint(goal = 4, board = board)
        val events = game.tick(0, quadKeys).events
        assertEnded(game, events, GameOverReason.GOAL_REACHED)
    }

    /**
     * A Sprint game with a flat I resting above the visible area, in the gap of row 20, so that dropping
     * it locks out and clears one line.
     */
    private fun aboutToLockOut(config: GameConfig): Game {
        val start = Game(config)
        start.start()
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
    fun theGoalWinsOverALockOutOnTheSameLock() {
        val game = aboutToLockOut(GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 1))

        val events = game.tick(0, listOf(Input.HardDrop)).events

        assertEquals(
            listOf(
                GameEvent.HardDropped(0),
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(3, 20), Cell(4, 20), Cell(5, 20), Cell(6, 20))),
                GameEvent.LinesCleared(listOf(20), points = 100, combo = 0, backToBack = false),
                GameEvent.GameOver(GameOverReason.GOAL_REACHED),
            ),
            events,
        )
        assertEquals(1, game.snapshot().lines)
    }

    @Test
    fun aLockOutShortOfTheGoalOrInMarathonStillEndsTheGame() {
        val configs = listOf(
            GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 2),
            GameConfig(seed = 42, sprintGoal = 1),
        )
        for (config in configs) {
            val game = aboutToLockOut(config)
            val events = game.tick(0, listOf(Input.HardDrop)).events
            assertEnded(game, events, GameOverReason.LOCK_OUT)
            assertTrue(events.none { it is GameEvent.LinesCleared })
            assertEquals(0, game.snapshot().lines)
        }
    }

    @Test
    fun elapsedTimeStopsAtTheLockThatReachesTheGoal() {
        val game = sprint(goal = 4)
        game.tick(0, aimAtColumnNine)

        // The upright I falls 17 rows at 1000 ms each and locks 499 ms after landing.
        val result = game.tick(60_000)

        assertEnded(game, result.events, GameOverReason.GOAL_REACHED)
        assertEquals(17_499L, result.snapshot.elapsedMs)
    }

    @Test
    fun inputsAndTicksAfterTheGoalDoNothing() {
        val game = sprint(goal = 4)
        game.tick(1234)

        val end = game.tick(500, quadKeys + listOf(Input.Hold, Input.HardDrop))

        assertEquals(GameEvent.GameOver(GameOverReason.GOAL_REACHED), end.events.last())
        assertEquals(1234L, end.snapshot.elapsedMs)

        val later = game.tick(5000, listOf(Input.Hold, Input.RotateCw, Input.HardDrop))
        assertTrue(later.events.isEmpty())
        assertEquals(end.snapshot, later.snapshot)
        game.pause()
        game.resume()
        assertEquals(GameStatus.GAME_OVER, game.status)
        assertFailsWith<IllegalStateException> { game.save() }
    }

    @Test
    fun aRestoredSprintGameStillEndsAtItsGoal() {
        val original = sprint(goal = 6, board = doubleThenQuadBoard, startLevel = 2)
        clearTheDouble(original)
        original.tick(700)
        original.pause()
        val saved = original.save()
        assertEquals(GameMode.SPRINT, saved.config.mode)
        assertEquals(6, saved.config.sprintGoal)

        val restored = Game.restore(saved)
        original.resume()
        restored.resume()
        val expected = original.tick(0, quadKeys)
        val actual = restored.tick(0, quadKeys)

        assertEnded(restored, actual.events, GameOverReason.GOAL_REACHED)
        assertEquals(expected, actual)
    }

    @Test
    fun zenCannotBeConfiguredYet() {
        val error = assertFailsWith<IllegalArgumentException> { GameConfig(seed = 1, mode = GameMode.ZEN) }
        assertTrue("ZEN" in error.message.orEmpty() && "#50" in error.message.orEmpty())
        assertFailsWith<IllegalArgumentException> { GameConfig(seed = 1).copy(mode = GameMode.ZEN) }
    }

    @Test
    fun aDefaultConfigIsAMarathonWithAGoalOfForty() {
        val config = GameConfig(seed = 1)

        assertEquals(GameMode.MARATHON, config.mode)
        assertEquals(40, config.sprintGoal)
    }

    @Test
    fun aGoalBelowOneIsRefused() {
        for (goal in listOf(0, -3)) {
            for (mode in listOf(GameMode.MARATHON, GameMode.SPRINT)) {
                val error = assertFailsWith<IllegalArgumentException> {
                    GameConfig(seed = 1, mode = mode, sprintGoal = goal)
                }
                assertEquals("sprintGoal must be at least 1, was $goal", error.message)
            }
        }
    }

    @Test
    fun aGoalOfOneIsReachedByTheFirstLine() {
        val game = sprint(goal = 1, board = Board.fromText("#########."))

        val events = game.tick(0, quadKeys).events

        assertEnded(game, events, GameOverReason.GOAL_REACHED)
        assertEquals(1, game.snapshot().lines)
    }
}
