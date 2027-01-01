package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sprint mode (ENGINE.md section 17). Seed 42 deals I, O, J first. */
class SprintTest {

    /** Turns the I piece upright and carries it to column 9. */
    private val aimAtColumnNine = listOf(Input.RotateCw) + List(4) { moveRight }.flatten()

    /** The bottom four rows lack only column 9. */
    private val quadBoard = Board.fromText(rowsOpenOnTheRight(4).joinToString("\n"))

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
                GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 2800, combo = 0, backToBack = false),
                GameEvent.FullClear,
                GameEvent.GameOver(GameOverReason.GOAL_REACHED),
            ),
            result.events.takeLast(4),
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
                // 17 rows of hard drop, a quad and the bonus for the empty board.
                score = 2834,
                lines = 4,
                combo = 0,
                backToBack = true,
                stats = GameStats(pieces = 1, quads = 1),
                gameOverReason = GameOverReason.GOAL_REACHED,
                linesLeft = 0,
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
        val game = sprint(goal = 6, board = doubleThenQuadBoard())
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
        val game = sprint(goal = 40, board = doubleThenQuadBoard(), startLevel = 3)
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
        val board = quadThenBlockOutBoard()

        val short = sprint(goal = 5, board = board)
        assertEnded(short, short.tick(0, quadKeys).events, GameOverReason.BLOCK_OUT)

        val game = sprint(goal = 4, board = board)
        val events = game.tick(0, quadKeys).events
        assertEnded(game, events, GameOverReason.GOAL_REACHED)
    }

    @Test
    fun theGoalWinsOverALockOutOnTheSameLock() {
        val game = aboutToLockOutOnFullRow(GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 1))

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
            val game = aboutToLockOutOnFullRow(config)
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
        val original = sprint(goal = 6, board = doubleThenQuadBoard(), startLevel = 2)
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
    fun theLinesLeftStartAtTheGoalAndCountDown() {
        val single = Board.fromText(rowsOpenOnTheRight(1).joinToString("\n"))
        val one = sprint(goal = 40, board = single)
        assertEquals(40, one.snapshot().linesLeft)
        assertEquals(39, one.tick(0, quadKeys).snapshot.linesLeft)

        val four = sprint(goal = 40)
        assertEquals(36, four.tick(0, quadKeys).snapshot.linesLeft)
    }

    @Test
    fun theLinesLeftNeverGoBelowZero() {
        for (goal in listOf(2, 4)) {
            val snapshot = sprint(goal = goal).tick(0, quadKeys).snapshot

            assertEquals(4, snapshot.lines)
            assertEquals(0, snapshot.linesLeft, "goal $goal")
        }
    }

    @Test
    fun aModeWithoutAGoalHasNoLinesLeft() {
        for (mode in GameMode.entries - setOf(GameMode.SPRINT, GameMode.CHEESE)) {
            val game = Game(GameConfig(seed = 42, mode = mode), quadBoard)
            assertNull(game.snapshot().linesLeft, "$mode before the start")
            game.start()

            assertNull(game.tick(0, quadKeys).snapshot.linesLeft, "$mode after a quad")
        }
    }

    @Test
    fun aRestoredSprintShowsTheLinesLeftAtOnce() {
        val game = sprint(goal = 10)
        game.tick(0, quadKeys)
        game.pause()

        assertEquals(6, Game.restore(game.save()).snapshot().linesLeft)
    }

    @Test
    fun aSprintThatHasNotStartedShowsTheGoal() {
        val game = Game(GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 40))

        assertEquals(GameStatus.READY, game.status)
        assertEquals(40, game.snapshot().linesLeft)
    }

    @Test
    fun aSprintThatTopsOutShortOfTheGoalKeepsTheLinesLeft() {
        val game = sprint(goal = 40, board = Board.fromText(rowsOpenOnTheRight(1).joinToString("\n")))
        game.tick(0, quadKeys)
        // Hard drops in the spawn columns fill no row, so the stack tops out.
        repeat(40) { game.tick(0, listOf(Input.HardDrop)) }

        val snapshot = game.snapshot()
        assertEquals(GameStatus.GAME_OVER, snapshot.status)
        assertTrue(snapshot.gameOverReason != GameOverReason.GOAL_REACHED, "${snapshot.gameOverReason}")
        assertEquals(1, snapshot.lines)
        assertEquals(39, snapshot.linesLeft)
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

    @Test
    fun theReasonOfTheGameOverIsInTheSnapshotOnlyOnceTheGameHasEnded() {
        val ready = Game(GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 4), quadBoard)
        assertNull(ready.snapshot().gameOverReason)
        assertNull(ready.start().snapshot.gameOverReason)
        ready.pause()
        assertNull(ready.snapshot().gameOverReason)
        ready.resume()

        val end = ready.tick(0, quadKeys)

        assertEquals(GameEvent.GameOver(GameOverReason.GOAL_REACHED), end.events.last())
        assertEquals(GameOverReason.GOAL_REACHED, end.snapshot.gameOverReason)
        assertEquals(GameOverReason.GOAL_REACHED, ready.snapshot().gameOverReason)
    }

    @Test
    fun aSprintSnapshotSaysSoWhenNewStartedAndRestored() {
        val game = Game(GameConfig(seed = 42, mode = GameMode.SPRINT))
        assertEquals(GameMode.SPRINT, game.snapshot().mode)
        assertEquals(GameMode.SPRINT, game.start().snapshot.mode)
        game.pause()
        assertEquals(GameMode.SPRINT, Game.restore(game.save()).snapshot().mode)
    }
}
