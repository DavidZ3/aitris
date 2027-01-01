package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Zen mode (ENGINE.md section 17). Seed 42 deals I, O, J first. */
class ZenTest {

    private val zenConfig = GameConfig(seed = 42, mode = GameMode.ZEN)

    private val otherConfigs = listOf(
        GameConfig(seed = 42),
        GameConfig(seed = 42, mode = GameMode.SPRINT),
    )

    private val empty = ".........."

    /**
     * An I at (3, 18) rests above the visible area in the gap of row 20: dropping it locks out, and
     * completes row 20 too. The next piece, an O, would fit on this board, so only the lock-out clears it.
     */
    private val lockOutBoard =
        (List(19) { empty } + "###....###" + "###...####" + List(19) { empty }).joinToString("\n")

    /** Blocks in column 6 of rows 19 to 21, where the I spawns and is raised to, and the O does not. */
    private val holdBlockOutBoard = (List(3) { "......#..." } + List(19) { empty }).joinToString("\n")

    /** Blocks where the O spawns and is raised to, clear of an I lying on the floor. */
    private val oBlockOutBoard = (List(3) { "....##...." } + List(18) { empty }).joinToString("\n")

    /** A PLAYING game restored from a seed-42 game, after [change] has edited its saved state. */
    private fun restored(config: GameConfig, change: (SavedGame) -> SavedGame): Game {
        val start = Game(config)
        start.start()
        start.pause()
        return Game.restore(change(start.save())).also { it.resume() }
    }

    /** The I piece about to lock out, with a history that the reset has to keep or end. */
    private fun aboutToLockOut(config: GameConfig): Game = restored(config) {
        it.copy(
            boardText = lockOutBoard,
            active = ActivePiece(PieceType.I, Rotation.SPAWN, 3, 18),
            lowestY = 18,
            hold = PieceType.T,
            holdAvailable = false,
            score = 1234,
            lines = 12,
            combo = 3,
            backToBack = true,
            elapsedMs = 5000,
            stats = GameStats(pieces = 20, singles = 4, quads = 2),
        )
    }

    /** An O in play and an I in hold that does not fit; every per-piece timer of the O is mid-way. */
    private fun aboutToBlockOutByHold(config: GameConfig): Game = restored(config) {
        it.copy(
            boardText = holdBlockOutBoard,
            active = ActivePiece(PieceType.O, Rotation.SPAWN, 4, 5),
            hold = PieceType.I,
            holdAvailable = true,
            score = 1234,
            lines = 12,
            combo = 3,
            backToBack = true,
            elapsedMs = 5000,
            gravityAccumulator = 900.0,
            lowestY = 2,
            lockTimerMs = 499,
            lockResets = 15,
            lastActionWasRotation = true,
            lastKickIndex = 4,
            stats = GameStats(pieces = 20, singles = 4, quads = 2),
        )
    }

    private fun assertNeverEnded(game: Game, events: List<GameEvent>) {
        assertTrue(events.none { it is GameEvent.GameOver })
        assertEquals(GameStatus.PLAYING, game.status)
    }

    @Test
    fun aBlockOutAtStartClearsTheBoardAndSpawnsThePiece() {
        val game = Game(zenConfig, blockedSpawnBoard())

        val result = game.start()

        assertEquals(listOf(GameEvent.BoardReset, GameEvent.Spawned(PieceType.I)), result.events)
        assertNeverEnded(game, result.events)
        assertEquals(Board.empty(), result.snapshot.board)
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 3, 17), result.snapshot.active)
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 3, -2), result.snapshot.ghost)
        assertEquals(GameStats(), result.snapshot.stats)
    }

    @Test
    fun aBlockOutAfterALineClearKeepsTheClearAndEndsTheCombo() {
        val game = Game(zenConfig, quadThenBlockOutBoard())
        val before = game.start().snapshot
        val following = Game(zenConfig).also { it.start() }.tick(0, listOf(Input.HardDrop)).snapshot.next

        val result = game.tick(0, quadKeys)

        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(9, 0), Cell(9, 1), Cell(9, 2), Cell(9, 3))),
                GameEvent.LinesCleared(listOf(0, 1, 2, 3), points = 800, combo = 0, backToBack = false),
                GameEvent.BoardReset,
                GameEvent.Spawned(PieceType.O),
            ),
            result.events.takeLast(4),
        )
        assertEquals(1, result.events.count { it == GameEvent.BoardReset })
        assertNeverEnded(game, result.events)
        val spawn = ActivePiece(PieceType.O, Rotation.SPAWN, 4, 18)
        assertEquals(
            before.copy(
                board = Board.empty(),
                active = spawn,
                ghost = Board.empty().ghostOf(spawn),
                next = following,
                score = 834,
                lines = 4,
                combo = -1,
                backToBack = true,
                stats = GameStats(pieces = 1, quads = 1),
            ),
            result.snapshot,
        )
    }

    @Test
    fun aLockOutClearsTheBoardWithThePieceAndClearsNoLine() {
        val game = aboutToLockOut(zenConfig.copy(sprintGoal = 1))
        val before = game.snapshot()

        val result = game.tick(0, listOf(Input.HardDrop))

        assertEquals(
            listOf(
                GameEvent.HardDropped(0),
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(3, 20), Cell(4, 20), Cell(5, 20), Cell(6, 20))),
                GameEvent.BoardReset,
                GameEvent.Spawned(PieceType.O),
            ),
            result.events,
        )
        assertNeverEnded(game, result.events)
        val spawn = ActivePiece(PieceType.O, Rotation.SPAWN, 4, 18)
        assertEquals(
            before.copy(
                board = Board.empty(),
                active = spawn,
                ghost = Board.empty().ghostOf(spawn),
                next = result.snapshot.next,
                holdAvailable = true,
                combo = -1,
                stats = GameStats(pieces = 21, singles = 4, quads = 2),
            ),
            result.snapshot,
        )
        assertEquals(before.next.drop(1), result.snapshot.next.dropLast(1))
    }

    @Test
    fun aTSpinThatLocksOutInZenIsNotReportedOrScored() {
        val rows = MutableList(40) { empty }
        rows[39 - 20] = "...#.#...."
        rows[39 - 22] = "...#......"
        val game = restored(zenConfig) {
            it.copy(
                boardText = rows.joinToString("\n"),
                active = ActivePiece(PieceType.T, Rotation.REVERSE, 3, 20),
                lowestY = 20,
                lastActionWasRotation = true,
            )
        }

        val result = game.tick(0, listOf(Input.HardDrop))

        assertEquals(
            listOf(
                GameEvent.HardDropped(0),
                GameEvent.PieceLocked(PieceType.T, listOf(Cell(4, 20), Cell(3, 21), Cell(4, 21), Cell(5, 21))),
                GameEvent.BoardReset,
                GameEvent.Spawned(PieceType.O),
            ),
            result.events,
        )
        assertEquals(0L, result.snapshot.score)
        assertEquals(false, result.snapshot.backToBack)
    }

    @Test
    fun aBlockOutCausedByHoldLeavesTheSwapDone() {
        val game = aboutToBlockOutByHold(zenConfig)
        val before = game.snapshot()

        val result = game.tick(0, listOf(Input.Hold, Input.Hold))

        assertEquals(
            listOf(GameEvent.Held(PieceType.O), GameEvent.BoardReset, GameEvent.Spawned(PieceType.I)),
            result.events,
        )
        assertNeverEnded(game, result.events)
        val spawn = ActivePiece(PieceType.I, Rotation.SPAWN, 3, 17)
        assertEquals(
            before.copy(
                board = Board.empty(),
                active = spawn,
                ghost = Board.empty().ghostOf(spawn),
                hold = PieceType.O,
                holdAvailable = false,
                combo = -1,
            ),
            result.snapshot,
        )
    }

    @Test
    fun aBlockOutByTheFirstHoldTakesThePieceFromTheQueue() {
        val game = restored(zenConfig) {
            it.copy(boardText = oBlockOutBoard, active = ActivePiece(PieceType.I, Rotation.SPAWN, 3, -2), lowestY = -2)
        }
        val before = game.snapshot()

        val result = game.tick(0, listOf(Input.Hold))

        assertEquals(
            listOf(GameEvent.Held(PieceType.I), GameEvent.BoardReset, GameEvent.Spawned(PieceType.O)),
            result.events,
        )
        assertEquals(PieceType.I, result.snapshot.hold)
        assertEquals(PieceType.O, result.snapshot.active?.type)
        assertEquals(before.next.drop(1), result.snapshot.next.dropLast(1))
    }

    @Test
    fun thePieceAfterAResetStartsWithFreshTimers() {
        val game = aboutToBlockOutByHold(zenConfig)

        game.tick(0, listOf(Input.Hold))

        val saved = game.save()
        assertEquals(0.0, saved.gravityAccumulator)
        assertEquals(17, saved.lowestY)
        assertEquals(0, saved.lockTimerMs)
        assertEquals(0, saved.lockResets)
        assertEquals(false, saved.lastActionWasRotation)
        assertEquals(0, saved.lastKickIndex)
    }

    @Test
    fun heldSoftDropCarriesOverAResetAsOverANormalSpawn() {
        val game = aboutToBlockOutByHold(zenConfig)
        game.tick(0, listOf(Input.SoftDropPressed, Input.Hold))

        // Level 1 soft drop is 50 ms per row, counted from the spawn.
        assertEquals(17, game.tick(49).snapshot.active?.y)
        assertEquals(16, game.tick(1).snapshot.active?.y)
        assertEquals(1235L, game.snapshot().score)
    }

    @Test
    fun aHeldDirectionCarriesOverAResetAsOverANormalSpawn() {
        val game = aboutToBlockOutByHold(zenConfig)
        game.tick(0, listOf(Input.MoveLeftPressed, Input.Hold))

        // Auto-shift repeats 170 ms after the press.
        assertEquals(3, game.tick(169).snapshot.active?.x)
        assertEquals(2, game.tick(1).snapshot.active?.x)
    }

    @Test
    fun timeLeftInTheTickRunsForThePieceAfterALockOut() {
        fun game() = aboutToLockOut(zenConfig)

        // The grounded I locks out at 500 ms. The O then needs 1000 ms for its first row.
        val short = game().tick(1499)
        val whole = game().tick(1500)

        assertEquals(1, whole.events.count { it == GameEvent.BoardReset })
        assertEquals(18, short.snapshot.active?.y)
        assertEquals(17, whole.snapshot.active?.y)
        assertEquals(6500L, whole.snapshot.elapsedMs)

        val stepped = game()
        val events = List(1500) { stepped.tick(1).events }.flatten()
        assertEquals(whole.events, events)
        assertEquals(whole.snapshot, stepped.snapshot())
    }

    @Test
    fun aLockOutThatResetsTheBoardEndsASoftDrop() {
        val game = aboutToLockOut(zenConfig)
        val locked = game.tick(500, listOf(Input.SoftDropPressed))
        assertTrue(GameEvent.BoardReset in locked.events)

        assertEquals(18, game.tick(999).snapshot.active?.y)
        assertEquals(17, game.tick(1).snapshot.active?.y)
    }

    @Test
    fun inputsLeftInTheTickApplyToThePieceAfterAReset() {
        val game = aboutToLockOut(zenConfig)

        val result = game.tick(0, listOf(Input.HardDrop) + moveLeft + Input.HardDrop)

        assertEquals(
            GameEvent.PieceLocked(PieceType.O, listOf(Cell(3, 0), Cell(4, 0), Cell(3, 1), Cell(4, 1))),
            result.events.filterIsInstance<GameEvent.PieceLocked>().last(),
        )
        assertEquals(PieceType.J, result.snapshot.active?.type)
    }

    @Test
    fun theSameBoardsStillEndAMarathonAndASprint() {
        for (config in otherConfigs) {
            val atStart = Game(config, blockedSpawnBoard())
            assertEquals(listOf<GameEvent>(GameEvent.GameOver(GameOverReason.BLOCK_OUT)), atStart.start().events)

            val afterClear = Game(config, quadThenBlockOutBoard()).also { it.start() }
            assertEnded(afterClear, afterClear.tick(0, quadKeys).events, GameOverReason.BLOCK_OUT)

            val lockOut = aboutToLockOut(config)
            assertEnded(lockOut, lockOut.tick(0, listOf(Input.HardDrop)).events, GameOverReason.LOCK_OUT)

            val hold = aboutToBlockOutByHold(config)
            assertEnded(hold, hold.tick(0, listOf(Input.Hold)).events, GameOverReason.BLOCK_OUT)
        }
    }

    private fun assertEnded(game: Game, events: List<GameEvent>, reason: GameOverReason) {
        assertEquals(GameEvent.GameOver(reason), events.last())
        assertTrue(events.none { it == GameEvent.BoardReset })
        assertEquals(GameStatus.GAME_OVER, game.status)
        assertNull(game.snapshot().active)
    }

    @Test
    fun theLevelStaysAtTheStartLevelAndNoGoalEndsTheGame() {
        for (startLevel in listOf(1, 3)) {
            val config = zenConfig.copy(startLevel = startLevel, sprintGoal = 40)
            val game = restored(config) {
                it.copy(boardText = rowsOpenOnTheRight(4).joinToString("\n"), lines = 39)
            }

            val result = game.tick(0, quadKeys)

            assertEquals(43, result.snapshot.lines)
            assertEquals(startLevel, result.snapshot.level)
            assertTrue(result.events.none { it is GameEvent.LevelUp })
            assertEquals(GameEvent.Spawned(PieceType.O), result.events.last())
            assertNeverEnded(game, result.events)
        }
    }

    @Test
    fun aLongRunWithoutSteeringNeverEnds() {
        val game = Game(zenConfig)
        game.start()
        var resets = 0

        repeat(2000) { drop ->
            val result = game.tick(0, listOf(Input.HardDrop))
            assertNeverEnded(game, result.events)
            assertTrue(result.events.last() is GameEvent.Spawned, "no spawn after drop $drop")
            val inTick = result.events.count { it == GameEvent.BoardReset }
            assertTrue(inTick <= 1, "$inTick resets in drop $drop")
            if (inTick == 1) assertEquals(Board.empty(), result.snapshot.board)
            resets += inTick
        }

        assertEquals(2000, game.snapshot().stats.pieces)
        assertTrue(resets > 1, "only $resets resets")
    }

    @Test
    fun aGameThatHasResetItsBoardRestoresAndContinuesEqually() {
        val original = Game(zenConfig)
        original.start()
        var drops = 0
        while (GameEvent.BoardReset !in original.tick(0, listOf(Input.HardDrop)).events) {
            assertTrue(++drops < 200, "no board reset after $drops drops")
        }
        original.tick(700, listOf(Input.HardDrop))
        original.pause()
        val saved = original.save()
        val restored = Game.restore(saved)
        assertEquals(saved, restored.save())

        original.resume()
        restored.resume()
        var later = 0
        repeat(40) {
            val expected = original.tick(300, listOf(Input.HardDrop))
            val actual = restored.tick(300, listOf(Input.HardDrop))
            assertEquals(expected, actual)
            later += actual.events.count { it == GameEvent.BoardReset }
        }
        assertTrue(later > 0, "the continuation should reset again")
    }

    @Test
    fun aZenSnapshotSaysSoWhenNewStartedAndRestored() {
        val game = Game(zenConfig)
        assertEquals(GameMode.ZEN, game.snapshot().mode)
        assertEquals(GameMode.ZEN, game.start().snapshot.mode)
        game.pause()
        assertEquals(GameMode.ZEN, Game.restore(game.save()).snapshot().mode)
    }

    @Test
    fun aZenGameHasNoGameOverReasonAfterABoardReset() {
        val game = aboutToLockOut(zenConfig)

        val result = game.tick(0, listOf(Input.HardDrop))

        assertTrue(GameEvent.BoardReset in result.events)
        assertNull(result.snapshot.gameOverReason)
    }
}
