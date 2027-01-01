package dev.aitris.engine

import java.lang.reflect.Modifier
import java.util.Collections
import java.util.IdentityHashMap

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

private const val MAX_LOCK_WAIT_MS = 20_000

class SaveRestoreTest {

    private val releaseAll = listOf(Input.MoveLeftReleased, Input.MoveRightReleased, Input.SoftDropReleased)

    private fun playFor(game: Game, steps: List<Pair<Long, List<Input>>>) {
        for ((dt, inputs) in steps) game.tick(dt, inputs)
    }

    /** Ticks both games with the same input and checks they agree. Returns the original's result. */
    private fun tickBoth(original: Game, restored: Game, dtMs: Long, inputs: List<Input> = emptyList()): TickResult {
        val a = original.tick(dtMs, inputs)
        val b = restored.tick(dtMs, inputs)
        assertEquals(a.snapshot, b.snapshot)
        assertEquals(a.events, b.events)
        return a
    }

    /** Ticks 1 ms at a time until a piece locks, and returns the events of that millisecond. */
    private fun tickUntilLock(game: Game): List<GameEvent> {
        repeat(MAX_LOCK_WAIT_MS) {
            val events = game.tick(1).events
            if (events.any { it is GameEvent.PieceLocked }) return events
        }
        fail("no piece locked within $MAX_LOCK_WAIT_MS ms")
    }

    private fun repeatedMove(move: List<Input>, count: Int): List<Input> = List(count) { move }.flatten()

    private fun spawnedType(events: List<GameEvent>): PieceType = (events.last() as GameEvent.Spawned).type

    @Test
    fun roundTripRestoresIdenticalSnapshot() {
        val script = scriptedInputs(99, 400)
        val original = Game(GameConfig(seed = 1234))
        original.start()
        playFor(original, script.take(200))
        original.tick(0, releaseAll)
        assertEquals(GameStatus.PLAYING, original.status)
        original.pause()

        val saved = original.save()
        val restored = Game.restore(saved)

        assertEquals(original.snapshot(), restored.snapshot())
        assertEquals(GameStatus.PAUSED, restored.status)
    }

    @Test
    fun restoredGameContinuesIdentically() {
        val script = scriptedInputs(99, 400)
        val original = Game(GameConfig(seed = 1234))
        original.start()
        playFor(original, script.take(200))
        original.tick(0, releaseAll)
        original.pause()
        val restored = Game.restore(original.save())

        original.resume()
        restored.resume()
        for ((dt, inputs) in script.drop(200)) {
            val a = original.tick(dt, inputs)
            val b = restored.tick(dt, inputs)
            assertEquals(a.snapshot, b.snapshot)
            assertEquals(a.events, b.events)
        }
    }

    /**
     * Fields whose value may differ between an original and a restored game, keyed by field path
     * (`Game.events`). Keep this list short: a difference that is not listed here fails the test.
     */
    private val stateAllowList = mapOf(
        "Game.events" to "output buffer holding the events of the last tick, not game state",
    )

    /**
     * Compares the private state of [expected] and [actual] by reflection, and fails loudly on anything it
     * cannot inspect. It walks every instance field of each engine object (including fields inherited from
     * superclasses and captured variables of lambdas and anonymous objects), the elements of arrays and
     * collections, and the outer instance of inner classes (compared through the outer object). Other values
     * (strings, numbers, enums, library objects) are compared with `equals`. Each object is walked once, so
     * shared references and cycles are fine. Static fields are skipped: both games share them, so they cannot
     * hold per-game state (PIT adds a static, non-final coverage probe to each class). Not covered: values
     * whose `equals` ignores their state.
     */
    private fun assertSameState(expected: Any?, actual: Any?, path: String, where: String, visited: MutableSet<Any>) {
        if (path in stateAllowList) return
        val message = "state differs at $path, $where"
        if (expected == null || actual == null) {
            assertEquals(expected, actual, message)
            return
        }
        if (expected.javaClass.isArray) {
            assertTrue(actual.javaClass.isArray, message)
            val size = java.lang.reflect.Array.getLength(expected)
            assertEquals(size, java.lang.reflect.Array.getLength(actual), message)
            for (i in 0 until size) {
                val left = java.lang.reflect.Array.get(expected, i)
                val right = java.lang.reflect.Array.get(actual, i)
                assertSameState(left, right, "$path[$i]", where, visited)
            }
            return
        }
        if (expected is Collection<*>) {
            assertTrue(actual is Collection<*>, message)
            val left = expected.toList()
            val right = actual.toList()
            assertEquals(left.size, right.size, message)
            for (i in left.indices) assertSameState(left[i], right[i], "$path[$i]", where, visited)
            return
        }
        if (!isEngineObject(expected)) {
            assertEquals(expected, actual, message)
            return
        }
        if (!visited.add(expected)) return
        assertEquals(expected.javaClass, actual.javaClass, message)
        for (cls in classChain(expected.javaClass)) {
            for (field in cls.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (field.name == "this\$0") continue
                field.isAccessible = true
                assertSameState(field.get(expected), field.get(actual), "$path.${field.name}", where, visited)
            }
        }
    }

    private fun classChain(start: Class<*>): List<Class<*>> =
        generateSequence(start) { it.superclass }.takeWhile { it != Any::class.java }.toList()

    private fun isEngineObject(value: Any): Boolean =
        value.javaClass.name.startsWith("dev.aitris.engine.") && value !is Enum<*>

    /** What the checkpoint test has reached, so its guards can check that each kind of state really occurred. */
    private class Coverage {
        var compared = 0
        var rotationFlag = 0
        var gravityRemainder = 0
        var liftedPiece = 0
        var linesCleared = 0
        var levelTwo = 0
        var comboOfOneOrMore = 0
        var backToBack = 0
        var kick = 0
        var sprint = 0
        var junkCleared = 0

        fun record(saved: SavedGame) {
            if (saved.lastActionWasRotation) rotationFlag++
            if (saved.gravityAccumulator != 0.0) gravityRemainder++
            saved.active?.let { if (saved.lowestY != it.y) liftedPiece++ }
            if (saved.lines > 0) linesCleared++
            if (saved.level > 1) levelTwo++
            if (saved.combo >= 1) comboOfOneOrMore++
            if (saved.backToBack) backToBack++
            if (saved.lastKickIndex != 0) kick++
            if (saved.config.mode == GameMode.SPRINT) sprint++
            if ((saved.junk?.cleared ?: 0) > 0) junkCleared++
        }
    }

    /**
     * Pauses [original], checks the saved state and the private state of a restored copy against it, and
     * then runs both games through [continuation], which must give identical snapshots and events.
     */
    private fun checkRestoreAt(
        original: Game,
        continuation: List<Pair<Long, List<Input>>>,
        where: String,
        coverage: Coverage,
    ) {
        original.pause()
        val saved = original.save()
        val restored = Game.restore(saved)
        assertEquals(saved, restored.save(), "saved state differs at $where")
        assertSameState(original, restored, "Game", where, Collections.newSetFromMap(IdentityHashMap()))
        coverage.record(saved)
        original.resume()
        restored.resume()
        for ((dt, inputs) in continuation) {
            val a = original.tick(dt, inputs)
            val b = restored.tick(dt, inputs)
            assertEquals(a.snapshot, b.snapshot, "snapshot differs at $where")
            assertEquals(a.events, b.events, "events differ at $where")
        }
        coverage.compared++
    }

    /**
     * Saves after every entry 1..340 of two scripts (seed 99 and seed 2; each game is rebuilt from the start),
     * and at five fixture states that the scripts never reach: after the first quad and after the second quad
     * (lines cleared, level 2, combo, back-to-back), right after a kicked rotation, in a sprint and in a cheese game. Seed 99 saves after many
     * rotations, holds and moves; seed 2 saves while pieces are lifted above their lowest row. Each checkpoint
     * compares the saved state and the full private state of both games, then runs both for 60 more entries.
     */
    @Test
    fun restoreAtManyCheckpointsContinuesIdentically() {
        val coverage = Coverage()
        for (seed in listOf(99L, 2L)) {
            val script = scriptedInputs(seed, 400)
            for (checkpoint in 1..340) {
                val original = Game(GameConfig(seed = 1234))
                original.start()
                playFor(original, script.take(checkpoint))
                if (original.status != GameStatus.PLAYING) continue
                val where = "seed $seed, checkpoint $checkpoint"
                checkRestoreAt(original, script.drop(checkpoint).take(60), where, coverage)
            }
        }
        checkRestoreAt(playToFirstQuad(), scriptedInputs(7, 60), "after the first quad", coverage)
        checkRestoreAt(playToSecondQuad(), scriptedInputs(8, 60), "after the second quad", coverage)
        checkRestoreAt(kickedGame(), scriptedInputs(9, 60), "after a kicked rotation", coverage)
        val sprintConfig = GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 10)
        val secondQuad = listOf(0L to quadKeys)
        checkRestoreAt(playToFirstQuad(sprintConfig), secondQuad, "in a sprint one quad from the goal", coverage)
        checkRestoreAt(playedCheeseGame(), scriptedInputs(10, 60), "in a cheese game after a cleared junk row", coverage)

        assertTrue(coverage.compared >= 30, "only ${coverage.compared} checkpoints were compared")
        assertTrue(coverage.rotationFlag > 0, "no compared checkpoint had lastActionWasRotation set")
        assertTrue(coverage.gravityRemainder > 0, "no compared checkpoint had a nonzero gravity remainder")
        assertTrue(coverage.liftedPiece > 0, "no compared checkpoint had a piece above its lowest row")
        assertTrue(coverage.linesCleared > 0, "no compared checkpoint had lines cleared")
        assertTrue(coverage.levelTwo > 0, "no compared checkpoint was at level 2 or higher")
        assertTrue(coverage.comboOfOneOrMore > 0, "no compared checkpoint had a combo of at least 1")
        assertTrue(coverage.backToBack > 0, "no compared checkpoint had back-to-back active")
        assertTrue(coverage.kick > 0, "no compared checkpoint had lastKickIndex != 0")
        assertTrue(coverage.sprint > 0, "no compared checkpoint was a sprint game")
        assertTrue(coverage.junkCleared > 0, "no compared checkpoint had a cleared junk row")
    }

    /**
     * A cheese game of seed 42 just after its first junk row is cleared: the top hole is in column 5, where an
     * upright I falls in.
     */
    private fun playedCheeseGame(): Game {
        val game = Game(GameConfig(seed = 42, mode = GameMode.CHEESE, cheeseGoal = 20))
        game.start()
        game.tick(0, listOf(Input.RotateCw, Input.HardDrop))
        assertEquals(19, game.snapshot().linesLeft)
        return game
    }

    /** The lifted-piece board of [restoredLowestRowBelowALiftedPieceKeepsTheResetCount], after its kicked rotation. */
    private fun kickedGame(): Game {
        val game = Game(GameConfig(seed = 42, maxLockResets = 2), liftedBoard)
        game.start()
        game.tick(17000)
        game.tick(0, listOf(Input.RotateCw))
        assertEquals(4, game.save().lastKickIndex)
        return game
    }

    @Test
    fun saveOnReadyGameThrows() {
        val game = Game(GameConfig(seed = 42))
        assertFailsWith<IllegalStateException> { game.save() }
    }

    @Test
    fun saveOnGameOverGameThrows() {
        val game = Game(GameConfig(seed = 42), blockedSpawnBoard())
        game.start()
        assertEquals(GameStatus.GAME_OVER, game.status)
        assertFailsWith<IllegalStateException> { game.save() }
    }

    @Test
    fun savedBoardHasFortyLines() {
        val game = Game(GameConfig(seed = 42))
        game.start()
        game.pause()
        assertEquals(Board.HEIGHT, game.save().boardText.lines().size)
    }

    @Test
    fun savedBoardRestoresTheSameCells() {
        val board = Board.fromText(listOf("#.........", "##...#####", ".........#").joinToString("\n"))
        val game = Game(GameConfig(seed = 42), board)
        game.start()
        game.pause()
        assertEquals(board, Board.fromText(game.save().boardText))
    }

    @Test
    fun savedGravityAccumulatorSetsWhenThePieceFallsAfterRestore() {
        val original = Game(GameConfig(seed = 42))
        original.start()
        original.tick(1500)
        original.pause()

        val saved = original.save()
        // Level 1 falls one row per 1000 ms. The piece fell at 1000 ms, so 500 ms of progress is saved.
        assertEquals(500.0, saved.gravityAccumulator)
        assertEquals(16, saved.lowestY)
        assertEquals(0, saved.lockTimerMs)
        assertEquals(0, saved.lockResets)
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 3, 16), saved.active)

        val restored = Game.restore(saved)
        original.resume()
        restored.resume()
        // The next row is due at 2000 ms, so 499 ms after the save the piece is still at y = 16.
        val before = tickBoth(original, restored, 499)
        assertEquals(16, before.snapshot.active?.y)
        assertTrue(before.events.isEmpty())
        // At 2000 ms the piece falls to y = 15 in both games.
        val after = tickBoth(original, restored, 1)
        assertEquals(15, after.snapshot.active?.y)
        assertEquals(listOf<GameEvent>(), after.events)
    }

    /**
     * Level 1 piece on an empty board, grounded at y = -2 from 19000 ms. A left move at 19000 ms
     * resets the lock timer (resets = 1). After 300 more grounded ms the timer reads 300 and
     * the piece locks at 500 ms of grounded time.
     */
    private fun groundedGame(): Game {
        val game = Game(GameConfig(seed = 42, maxLockResets = 2))
        game.start()
        game.tick(19000)
        game.tick(0, moveLeft)
        game.tick(300)
        game.pause()
        return game
    }

    @Test
    fun savedLockTimerContinuesTheLockCountdown() {
        val original = groundedGame()

        val saved = original.save()
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 2, -2), saved.active)
        assertEquals(300, saved.lockTimerMs)
        assertEquals(1, saved.lockResets)
        assertEquals(-2, saved.lowestY)
        assertEquals(300.0, saved.gravityAccumulator)
        assertEquals(19300L, saved.elapsedMs)

        val restored = Game.restore(saved)
        original.resume()
        restored.resume()
        // 200 more grounded ms: not locked yet. One more ms reaches 500 and the piece locks.
        assertTrue(tickBoth(original, restored, 199).events.isEmpty())
        val locked = tickBoth(original, restored, 1)
        assertEquals(
            listOf(
                GameEvent.PieceLocked(
                    PieceType.I,
                    listOf(Cell(2, 0), Cell(3, 0), Cell(4, 0), Cell(5, 0)),
                ),
                GameEvent.Spawned(PieceType.O),
            ),
            locked.events,
        )
    }

    @Test
    fun restoredPieceStillUsesTheSavedLockResetCount() {
        val original = groundedGame()
        val restored = Game.restore(original.save())
        original.resume()
        restored.resume()

        // Cap is 2 and one reset is used, so this move resets the timer (resets = 2).
        tickBoth(original, restored, 0, moveRight)
        tickBoth(original, restored, 400)
        // The cap is reached, so this move does not reset the timer: it stays at 400.
        tickBoth(original, restored, 0, moveLeft)
        assertTrue(tickBoth(original, restored, 99).events.isEmpty())
        // The timer reaches 500 now. Both games lock the piece back at x = 2 in the same millisecond.
        val locked = tickBoth(original, restored, 1)
        assertEquals(GameEvent.PieceLocked(PieceType.I, listOf(Cell(2, 0), Cell(3, 0), Cell(4, 0), Cell(5, 0))), locked.events[0])
        assertEquals(GameEvent.Spawned(PieceType.O), locked.events[1])
    }

    /**
     * A one-row shelf at y = 4 (cols 0 to 4), empty rows 2 and 3 under it, and a two-row floor
     * at y = 0 and 1 (cols 0 to 8). Column 9 is empty everywhere.
     */
    private val ledgeBoard = Board.fromText(
        listOf("#####.....", "..........", "..........", "#########.", "#########.").joinToString("\n"),
    )

    @Test
    fun savedLowestRowAfterALedgeDecidesWhetherTheLockResetCounts() {
        val original = Game(GameConfig(seed = 42, maxLockResets = 2), ledgeBoard)
        original.start()
        original.tick(14000)
        original.tick(0, moveRight)
        original.tick(0, moveRight)
        original.pause()

        val saved = original.save()
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 5, 3), saved.active)
        assertEquals(3, saved.lowestY)
        assertEquals(2, saved.lockResets)
        assertEquals(0, saved.lockTimerMs)
        assertEquals(0.0, saved.gravityAccumulator)

        val restored = Game.restore(saved)
        original.resume()
        restored.resume()
        // The piece falls to y = 2, 1, 0 (at 15000, 16000 and 17000 ms). Going below the saved
        // lowest row (3) clears the reset count, and it lands on the floor at y = 0 without locking.
        assertTrue(tickBoth(original, restored, 3000).events.isEmpty())
        // Grounded at 17000 ms: the landing step set the timer to 1, so after 200 more ms it reads 201.
        assertTrue(tickBoth(original, restored, 200).events.isEmpty())
        // Both games fell below the saved lowest row, so the count was cleared: this move resets the timer.
        assertEquals(listOf<GameEvent>(GameEvent.Moved), tickBoth(original, restored, 0, moveLeft).events)
        // 499 ms after the move, not yet locked.
        assertTrue(tickBoth(original, restored, 499).events.isEmpty())
        // 500 ms after the move the piece locks at x = 4, y = 2.
        val locked = tickBoth(original, restored, 1)
        assertEquals(
            listOf(
                GameEvent.PieceLocked(
                    PieceType.I,
                    listOf(Cell(4, 2), Cell(5, 2), Cell(6, 2), Cell(7, 2)),
                ),
                GameEvent.Spawned(PieceType.O),
            ),
            locked.events,
        )
        assertEquals(original.save(), restored.save())
    }

    /**
     * Columns 3 to 6 are filled in rows 0 and 1, so an I piece dropped at x = 3 lands at y = 0 (SPAWN cells
     * on row 2). Clockwise rotation: kicks 0 to 3 are blocked (cells hit the support or the floor), and kick 4
     * (+1, +2) puts it at RIGHT (4, 2): two rows above its lowest row 0 (ENGINE.md 9, table I, SPAWN to RIGHT).
     */
    private val liftedBoard = Board.fromText(listOf("...####...", "...####...").joinToString("\n"))

    @Test
    fun restoredLowestRowBelowALiftedPieceKeepsTheResetCount() {
        val original = Game(GameConfig(seed = 42, maxLockResets = 2), liftedBoard)
        original.start()
        // The I piece lands at y = 0 after 17000 ms (17 rows at 1000 ms each).
        original.tick(17000)
        // Rotation lifts it to RIGHT (4, 2) (resets 1). One step right to x = 5 leaves the support:
        // column 7 is empty below, so the piece is airborne with resets = 2 (the cap).
        original.tick(0, listOf(Input.RotateCw))
        original.tick(0, moveRight)
        original.pause()

        val saved = original.save()
        assertEquals(ActivePiece(PieceType.I, Rotation.RIGHT, 5, 2), saved.active)
        // lowestY is the lowest row reached (0), not the piece row (2).
        assertEquals(0, saved.lowestY)
        assertEquals(2, saved.lockResets)
        assertEquals(0, saved.lockTimerMs)

        val restored = Game.restore(saved)
        original.resume()
        restored.resume()
        // The piece falls to y = 1 and y = 0 (not below lowestY 0 at y = 1, so no reset),
        // lands on the floor at 19000 ms with the timer at 1.
        assertTrue(tickBoth(original, restored, 2000).events.isEmpty())
        // 200 more grounded ms: timer 201.
        assertTrue(tickBoth(original, restored, 200).events.isEmpty())
        // The cap is reached, so this move does not reset: the timer keeps running (201).
        assertEquals(listOf<GameEvent>(GameEvent.Moved), tickBoth(original, restored, 0, moveRight).events)
        // 298 more ms: timer 499, not locked.
        assertTrue(tickBoth(original, restored, 298).events.isEmpty())
        // Timer reaches 500 in the original. A restored game that lost the lowest row would have reset.
        val locked = tickBoth(original, restored, 1)
        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(8, 0), Cell(8, 1), Cell(8, 2), Cell(8, 3))),
                GameEvent.Spawned(PieceType.O),
            ),
            locked.events,
        )
    }

    /**
     * Rows 12 and 13 are missing only columns 4 and 5, so the O piece (the second piece of seed 42)
     * completes them: a double. Rows 0 to 11 are missing only column 9, so I pieces dropped down
     * column 9 clear four rows each.
     */
    private val scoringBoard = Board.fromText(
        (listOf("####..####", "####..####") + List(12) { "#########." }).joinToString("\n"),
    )

    /**
     * Plays from the start to just after the first quad: a double, then a quad. The I piece that the
     * queue holds next is active afterwards, and the back-to-back chain is on with combo 0.
     */
    private fun playToFirstQuad(config: GameConfig = GameConfig(seed = 42)): Game {
        val game = Game(config, scoringBoard)
        // Seed 42 bag: I O J L Z S T | I O J S T L Z | L I T O J S Z. The first I goes to hold.
        assertEquals(listOf<GameEvent>(GameEvent.Spawned(PieceType.I)), game.start().events)
        assertEquals(
            listOf(GameEvent.Held(PieceType.I), GameEvent.Spawned(PieceType.O)),
            game.tick(0, listOf(Input.Hold)).events,
        )

        // O falls 6 rows (y 18 to 12) and locks 499 ms after landing at 6000 ms: a double worth 300 at level 1.
        assertEquals(
            listOf(
                GameEvent.PieceLocked(PieceType.O, listOf(Cell(4, 12), Cell(5, 12), Cell(4, 13), Cell(5, 13))),
                GameEvent.LinesCleared(rows = listOf(12, 13), points = 300, combo = 0, backToBack = false),
                GameEvent.Spawned(PieceType.J),
            ),
            game.tick(6499).events,
        )

        // Four pieces (J, L, Z, S) move to columns 0 to 2 or 6 to 8, so none touches column 9 or
        // blocks the spawn area, and no row is completed.
        val fillerMoves = listOf(
            repeatedMove(moveLeft, 3),
            repeatedMove(moveRight, 3),
            repeatedMove(moveLeft, 3),
            repeatedMove(moveRight, 3),
        )
        val afterFiller = listOf(PieceType.L, PieceType.Z, PieceType.S, PieceType.T)
        for (index in afterFiller.indices) {
            game.tick(0, fillerMoves[index])
            val events = tickUntilLock(game)
            assertEquals(2, events.size)
            assertEquals(GameEvent.Spawned(afterFiller[index]), events.last())
        }

        // The active T goes to hold, and the held I comes back at the spawn position.
        assertEquals(
            listOf(GameEvent.Held(PieceType.T), GameEvent.Spawned(PieceType.I)),
            game.tick(0, listOf(Input.Hold)).events,
        )

        // Quad 1: rotate clockwise (column 5), move right 4 columns to column 9, drop 17 rows (2 points each).
        // Score: 300 + 34 + 800 = 1134, lines 6, back-to-back on, combo 0.
        assertEquals(
            listOf(
                GameEvent.Rotated,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.HardDropped(17),
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(9, 0), Cell(9, 1), Cell(9, 2), Cell(9, 3))),
                GameEvent.LinesCleared(rows = listOf(0, 1, 2, 3), points = 800, combo = 0, backToBack = false),
                GameEvent.Spawned(PieceType.I),
            ),
            game.tick(0, quadKeys).events,
        )
        return game
    }

    /**
     * Plays from the start to just after the second quad: a double, then two back-to-back quads.
     * The O piece of the ninth piece is active afterwards, with combo 1 and back-to-back on.
     */
    private fun playToSecondQuad(): Game {
        val game = playToFirstQuad()
        // Quad 2 (the eighth piece, I): back-to-back, so 800 * 3 / 2 = 1200, plus combo 1 * 50 = 50 at level 1.
        // Drop 34. Score: 1134 + 34 + 1250 = 2418. Lines 10 reach level 2.
        assertEquals(
            listOf(
                GameEvent.Rotated,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.HardDropped(17),
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(9, 0), Cell(9, 1), Cell(9, 2), Cell(9, 3))),
                GameEvent.LinesCleared(rows = listOf(0, 1, 2, 3), points = 1250, combo = 1, backToBack = true),
                GameEvent.LevelUp(2),
                GameEvent.Spawned(PieceType.O),
            ),
            game.tick(0, quadKeys).events,
        )
        return game
    }

    @Test
    fun savedScoringAndQueueStateAfterTheFirstQuad() {
        val original = playToFirstQuad()
        original.pause()

        val saved = original.save()
        assertEquals(1134L, saved.score)
        assertEquals(6, saved.lines)
        assertEquals(1, saved.level)
        assertEquals(0, saved.combo)
        assertEquals(true, saved.backToBack)
        assertEquals(PieceType.T, saved.hold)
        assertEquals(true, saved.holdAvailable)
        // Queue after the first quad: the active piece is I (piece 8), then O J S T L (pieces 9 to 13).
        // Piece 14 (Z) is the only one left in bag 2.
        assertEquals(listOf(PieceType.O, PieceType.J, PieceType.S, PieceType.T, PieceType.L), saved.preview)
        assertEquals(listOf(PieceType.Z), saved.bagRemaining)
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 3, 17), saved.active)
        assertEquals(17, saved.lowestY)
        assertEquals(0, saved.lockResets)
        assertEquals(0.0, saved.gravityAccumulator)
    }

    @Test
    fun restoredQuadClearsWithTheSavedComboAndBackToBack() {
        val original = playToFirstQuad()
        original.pause()
        val restored = Game.restore(original.save())
        // Right after the restore both games report the same state, including combo 0 and back-to-back on.
        assertEquals(original.snapshot(), restored.snapshot())
        assertEquals(0, restored.snapshot().combo)
        assertEquals(true, restored.snapshot().backToBack)
        original.resume()
        restored.resume()

        // Quad 2 right after the restore: back-to-back on, so 800 * 3 / 2 = 1200; combo 0 -> 1, so + 50 * 1 * 1.
        // Points 1250 (a combo of 0 or a back-to-back flag of false would give 1200 or 800), level 1 -> 2.
        assertEquals(
            listOf(
                GameEvent.Rotated,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.Moved,
                GameEvent.HardDropped(17),
                GameEvent.PieceLocked(PieceType.I, listOf(Cell(9, 0), Cell(9, 1), Cell(9, 2), Cell(9, 3))),
                GameEvent.LinesCleared(rows = listOf(0, 1, 2, 3), points = 1250, combo = 1, backToBack = true),
                GameEvent.LevelUp(2),
                GameEvent.Spawned(PieceType.O),
            ),
            tickBoth(original, restored, 0, quadKeys).events,
        )
        assertEquals(1, restored.snapshot().combo)
        assertEquals(true, restored.snapshot().backToBack)
        assertEquals(2418L, restored.snapshot().score)
        assertEquals(original.save(), restored.save())
    }

    @Test
    fun restoredGameWithComboKeepsTheSameQueueAcrossTheBagRefill() {
        val original = playToSecondQuad()
        original.pause()
        val saved = original.save()
        assertEquals(1, saved.combo)
        assertEquals(true, saved.backToBack)
        assertEquals(2, saved.level)
        assertEquals(emptyList(), saved.bagRemaining)

        val restored = Game.restore(saved)
        // Right after the restore both games report combo 1, back-to-back on, level 2.
        assertEquals(original.snapshot(), restored.snapshot())
        assertEquals(1, restored.snapshot().combo)
        assertEquals(true, restored.snapshot().backToBack)
        original.resume()
        restored.resume()

        // Eight pieces (O J S T L Z L I), each moved away from column 9 and hard dropped. None
        // completes a row, so the queue crosses the bag refill (piece 15 is the first of bag 3).
        val drops = listOf(
            repeatedMove(moveLeft, 4),
            repeatedMove(moveRight, 3),
            repeatedMove(moveLeft, 3),
            repeatedMove(moveRight, 3),
            repeatedMove(moveLeft, 3),
            repeatedMove(moveRight, 3),
            repeatedMove(moveLeft, 3),
            repeatedMove(moveLeft, 3),
        ).map { it + Input.HardDrop }
        val spawned = mutableListOf<PieceType>()
        for (inputs in drops) {
            spawned += spawnedType(tickBoth(original, restored, 0, inputs).events)
        }
        // Spawned after each of the 8 locks: seed 42 pieces 10 to 17 are J S T L Z L I T.
        assertEquals(
            listOf(PieceType.J, PieceType.S, PieceType.T, PieceType.L, PieceType.Z, PieceType.L, PieceType.I, PieceType.T),
            spawned,
        )
        assertEquals(original.save(), restored.save())
    }

    @Test
    fun savedUsedHoldStaysUnavailableAfterRestore() {
        val original = Game(GameConfig(seed = 42))
        original.start()
        // The first Hold stores the I piece and spawns O. The hold is now used for this piece.
        assertEquals(
            listOf(GameEvent.Held(PieceType.I), GameEvent.Spawned(PieceType.O)),
            original.tick(0, listOf(Input.Hold)).events,
        )
        original.pause()

        val saved = original.save()
        assertEquals(PieceType.I, saved.hold)
        assertEquals(false, saved.holdAvailable)

        val restored = Game.restore(saved)
        original.resume()
        restored.resume()
        // A second Hold before the next lock does nothing, in both games.
        assertTrue(tickBoth(original, restored, 0, listOf(Input.Hold)).events.isEmpty())
        assertEquals(original.save(), restored.save())
    }

    @Test
    fun restoredGameDrawsTheSameBagPiecesAcrossTheRefill() {
        val original = Game(GameConfig(seed = 42))
        original.start()
        original.pause()

        val saved = original.save()
        // Seed 42 bag 1 is I O J L Z S T. After the first piece (I) and the preview, only T remains.
        assertEquals(listOf(PieceType.T), saved.bagRemaining)
        assertEquals(listOf(PieceType.O, PieceType.J, PieceType.L, PieceType.Z, PieceType.S), saved.preview)

        val restored = Game.restore(saved)
        original.resume()
        restored.resume()
        // Hard drop 8 pieces in a row. Spawned pieces after each lock: O J L Z S T I O (seed 42, pieces 2 to 9).
        val spawned = mutableListOf<PieceType>()
        repeat(8) {
            spawned += spawnedType(tickBoth(original, restored, 0, listOf(Input.HardDrop)).events)
        }
        assertEquals(
            listOf(PieceType.O, PieceType.J, PieceType.L, PieceType.Z, PieceType.S, PieceType.T, PieceType.I, PieceType.O),
            spawned,
        )
        assertEquals(original.save(), restored.save())
    }

    // Validation (ENGINE.md section 15): every rule rejects its first invalid value and accepts the boundary.

    /** A saved game with a piece in play, from a fresh seed-42 game. */
    private fun validSaved(): SavedGame {
        val game = Game(GameConfig(seed = 42))
        game.start()
        game.pause()
        return game.save()
    }

    private fun assertRejected(saved: SavedGame) {
        assertFailsWith<IllegalArgumentException> { Game.restore(saved) }
    }

    /** Restores [saved] and checks it ticks without throwing after resume. */
    private fun assertRestoresAndTicks(saved: SavedGame) {
        val game = Game.restore(saved)
        game.resume()
        game.tick(1000)
    }

    /** [boardText] of 40 lines with the cell at ([x], [y]) filled with an I. */
    private fun boardWithCell(x: Int, y: Int): String {
        val lines = MutableList(Board.HEIGHT) { ".".repeat(Board.WIDTH) }
        val row = Board.HEIGHT - 1 - y
        lines[row] = lines[row].replaceRange(x, x + 1, "I")
        return lines.joinToString("\n")
    }

    @Test
    fun restoreRejectsASavedGameWithNoActivePiece() {
        assertRejected(validSaved().copy(active = null))
    }

    @Test
    fun restoreRejectsAnActivePieceOverlappingTheBoard() {
        val saved = validSaved()
        val cell = saved.active!!.cells().first()
        assertRejected(saved.copy(boardText = boardWithCell(cell.x, cell.y)))
    }

    @Test
    fun restoreAcceptsAnActivePieceNextToFilledCells() {
        val saved = validSaved()
        val cell = saved.active!!.cells().first()
        assertRestoresAndTicks(saved.copy(boardText = boardWithCell(cell.x, cell.y - 1)))
    }

    @Test
    fun restoreRejectsAnActivePieceOutsideTheBoard() {
        val piece = validSaved().active!!
        assertRejected(validSaved().copy(active = piece.copy(x = -5)))
        assertRejected(validSaved().copy(active = piece.copy(x = Board.WIDTH)))
        assertRejected(validSaved().copy(active = piece.copy(y = -10)))
        assertRejected(validSaved().copy(active = piece.copy(y = Board.HEIGHT)))
    }

    @Test
    fun restoreAcceptsAnActivePieceTouchingTheFloorAndTheWalls() {
        val saved = validSaved()
        // A SPAWN I piece occupies its box row 2 and columns x to x + 3.
        assertRestoresAndTicks(saved.copy(active = ActivePiece(PieceType.I, Rotation.SPAWN, 0, -2)))
        assertRestoresAndTicks(saved.copy(active = ActivePiece(PieceType.I, Rotation.SPAWN, 6, -2)))
    }

    @Test
    fun restoreRejectsALevelBelowOne() {
        assertRejected(validSaved().copy(level = 0))
        assertRejected(validSaved().copy(level = -3))
    }

    @Test
    fun restoreAcceptsLevelOneAndALevelAboveTheGravityCap() {
        assertRestoresAndTicks(validSaved().copy(level = 1))
        assertRestoresAndTicks(validSaved().copy(level = 50))
    }

    @Test
    fun restoreRejectsNegativeLines() {
        assertRejected(validSaved().copy(lines = -1))
    }

    @Test
    fun restoreAcceptsZeroLines() {
        assertRestoresAndTicks(validSaved().copy(lines = 0))
    }

    @Test
    fun restoreRejectsNegativeScore() {
        assertRejected(validSaved().copy(score = -1L))
    }

    @Test
    fun restoreAcceptsZeroScore() {
        assertRestoresAndTicks(validSaved().copy(score = 0L))
    }

    @Test
    fun restoreRejectsAComboBelowMinusOne() {
        assertRejected(validSaved().copy(combo = -2))
    }

    @Test
    fun restoreAcceptsNoComboAndComboZero() {
        assertRestoresAndTicks(validSaved().copy(combo = -1))
        assertRestoresAndTicks(validSaved().copy(combo = 0))
    }

    @Test
    fun restoreRejectsNegativeLockResets() {
        assertRejected(validSaved().copy(lockResets = -1))
    }

    @Test
    fun restoreAcceptsZeroLockResets() {
        assertRestoresAndTicks(validSaved().copy(lockResets = 0))
    }

    @Test
    fun restoreRejectsANegativeLockTimer() {
        assertRejected(validSaved().copy(lockTimerMs = -1))
    }

    @Test
    fun restoreAcceptsAZeroLockTimer() {
        assertRestoresAndTicks(validSaved().copy(lockTimerMs = 0))
    }

    @Test
    fun restoreRejectsANegativeNaNOrInfiniteGravityAccumulator() {
        assertRejected(validSaved().copy(gravityAccumulator = -0.5))
        assertRejected(validSaved().copy(gravityAccumulator = Double.NaN))
        assertRejected(validSaved().copy(gravityAccumulator = Double.POSITIVE_INFINITY))
        assertRejected(validSaved().copy(gravityAccumulator = Double.NEGATIVE_INFINITY))
    }

    @Test
    fun restoreAcceptsZeroAndHugeGravityAccumulators() {
        assertRestoresAndTicks(validSaved().copy(gravityAccumulator = 0.0))
        assertRestoresAndTicks(validSaved().copy(gravityAccumulator = Double.MAX_VALUE))
    }

    @Test
    fun restoreRejectsNegativeElapsedTime() {
        assertRejected(validSaved().copy(elapsedMs = -1L))
    }

    @Test
    fun restoreAcceptsZeroElapsedTime() {
        assertRestoresAndTicks(validSaved().copy(elapsedMs = 0L))
    }

    /** [boardText] of 40 lines, empty except for [bottomRows], the last one at y = 0. */
    private fun boardWithBottomRows(bottomRows: List<String>): String =
        (List(Board.HEIGHT - bottomRows.size) { ".".repeat(Board.WIDTH) } + bottomRows).joinToString("\n")

    @Test
    fun restoreRejectsFiveFullRows() {
        assertRejected(validSaved().copy(boardText = boardWithBottomRows(List(5) { "IIIIIIIIII" })))
    }

    @Test
    fun restoreRejectsFourFullRowsAndARowThePieceWouldComplete() {
        val board = boardWithBottomRows(List(4) { "IIIIIIIIII" } + "III....III")
        assertRejected(validSaved().copy(boardText = board))
    }

    @Test
    fun restoreRejectsASingleFullRowInTheHiddenBuffer() {
        val lines = MutableList(Board.HEIGHT) { ".".repeat(Board.WIDTH) }
        lines[0] = "I".repeat(Board.WIDTH)
        assertRejected(validSaved().copy(boardText = lines.joinToString("\n")))
    }

    @Test
    fun restoreAcceptsRowsOneCellShortOfFull() {
        assertRestoresAndTicks(validSaved().copy(boardText = boardWithBottomRows(List(5) { "IIIIIIIII." })))
    }

    @Test
    fun restoreRejectsAKickIndexOutsideZeroToFour() {
        assertRejected(validSaved().copy(lastKickIndex = -1))
        assertRejected(validSaved().copy(lastKickIndex = 5))
    }

    @Test
    fun restoreAcceptsKickIndexesZeroAndFour() {
        assertRestoresAndTicks(validSaved().copy(lastActionWasRotation = true, lastKickIndex = 0))
        assertRestoresAndTicks(validSaved().copy(lastActionWasRotation = true, lastKickIndex = 4))
    }

    private fun withPreviewSize(size: Int): SavedGame {
        val saved = validSaved()
        return saved.copy(config = saved.config.copy(previewSize = size))
    }

    @Test
    fun restoreRejectsAPreviewSizeOutsideOneToOneHundred() {
        assertRejected(withPreviewSize(0))
        assertRejected(withPreviewSize(101))
        assertRejected(withPreviewSize(Int.MAX_VALUE))
    }

    @Test
    fun restoreAcceptsPreviewSizesOneAndOneHundred() {
        assertRestoresAndTicks(withPreviewSize(1))
        assertRestoresAndTicks(withPreviewSize(100))
    }

    @Test
    fun restoreRejectsAStartLevelBelowOne() {
        val saved = validSaved()
        assertRejected(saved.copy(config = saved.config.copy(startLevel = 0)))
    }

    @Test
    fun restoreRejectsALockTimerPastTheLockDelay() {
        assertRejected(validSaved().copy(lockTimerMs = GameConfig(seed = 42).lockDelayMs + 1))
    }

    @Test
    fun restoreAcceptsALockTimerEqualToTheLockDelay() {
        assertRestoresAndTicks(validSaved().copy(lockTimerMs = GameConfig(seed = 42).lockDelayMs))
    }

    /**
     * Plays [config] with scripted input, one millisecond at a time, and restores a save taken after
     * every millisecond and every input. Returns the largest lock timer saved.
     */
    private fun restoreEverySaveOf(config: GameConfig): Int {
        val game = Game(config)
        game.start()
        var largestTimer = 0
        fun saveAndRestore() {
            if (game.status != GameStatus.PLAYING) return
            val saved = game.save()
            Game.restore(saved)
            largestTimer = maxOf(largestTimer, saved.lockTimerMs)
        }
        for ((dt, inputs) in scriptedInputs(config.seed, 600)) {
            game.tick(0, inputs)
            saveAndRestore()
            repeat(dt.toInt()) {
                game.tick(1)
                saveAndRestore()
            }
            if (game.status != GameStatus.PLAYING) break
        }
        return largestTimer
    }

    @Test
    fun everySaveOfARealGameRestoresIncludingAPieceAboutToLock() {
        for (seed in 1L..4L) {
            for (lockDelayMs in listOf(0, 1, 30)) {
                val config = GameConfig(seed = seed, startLevel = 20, lockDelayMs = lockDelayMs, maxLockResets = 2)
                // One below the delay is the last millisecond before the lock.
                assertEquals(maxOf(lockDelayMs - 1, 0), restoreEverySaveOf(config), "seed $seed, delay $lockDelayMs")
            }
        }
    }

    @Test
    fun aDefaultGameSavedOneMillisecondBeforeLockingRestoresAndLocks() {
        val game = Game(GameConfig(seed = 42))
        game.start()
        // The I piece lands after 19 s on an empty board. Tick until its timer is 1 ms short of the delay.
        game.tick(19000)
        while (game.save().lockTimerMs < 499) game.tick(1)
        val restored = Game.restore(game.save())
        restored.resume()
        assertTrue(restored.tick(1).events.any { it is GameEvent.PieceLocked })
    }

    private val distinctStats = GameStats(pieces = 5, singles = 4, doubles = 3, triples = 2, quads = 1)

    @Test
    fun saveKeepsEveryStatsCounter() {
        val restored = Game.restore(validSaved().copy(stats = distinctStats))

        assertEquals(distinctStats, restored.snapshot().stats)
        assertEquals(distinctStats, restored.save().stats)
        restored.resume()
        assertEquals(distinctStats.copy(pieces = 6), restored.tick(0, listOf(Input.HardDrop)).snapshot.stats)
    }

    @Test
    fun restoreRejectsEachNegativeStatsCounter() {
        assertRejected(validSaved().copy(stats = distinctStats.copy(pieces = -1)))
        assertRejected(validSaved().copy(stats = distinctStats.copy(singles = -1)))
        assertRejected(validSaved().copy(stats = distinctStats.copy(doubles = -1)))
        assertRejected(validSaved().copy(stats = distinctStats.copy(triples = -1)))
        assertRejected(validSaved().copy(stats = distinctStats.copy(quads = -1)))
    }

    private fun savedCheese(cleared: Int, junkRowsOnBoard: Int): SavedGame {
        val game = Game(GameConfig(seed = 42, mode = GameMode.CHEESE, cheeseGoal = 20)).also { it.start() }
        val saved = game.save()
        return saved.copy(
            boardText = boardWithBottomRows(List(junkRowsOnBoard) { "XXXXXXXXX." }),
            junk = saved.junk!!.copy(cleared = cleared),
        )
    }

    @Test
    fun aSavedCheeseGameHoldsTheCounterAndTheGeneratorOfTheHoles() {
        // Nine numbers after the start, 7671158946680434525: one for each row (ENGINE.md section 17).
        assertEquals(JunkState(cleared = 0, rngState = -402872121668088806L), savedCheese(0, 9).junk)
        assertEquals(JunkState(cleared = 1, rngState = -402872121668088806L), playedCheeseGame().save().junk)
    }

    @Test
    fun restoreRejectsJunkThatDoesNotGoWithTheMode() {
        assertRejected(savedCheese(0, 9).copy(junk = null))
        // Without junk rows on the board, so that only the missing counter can be the reason.
        assertRejected(savedCheese(0, 0).copy(junk = null))
        assertRejected(validSaved().copy(junk = JunkState(0, 1L)))
    }

    @Test
    fun restoreRejectsJunkCellsOnTheBoardOfAnotherMode() {
        for (mode in GameMode.entries.filter { it != GameMode.CHEESE }) {
            val saved = validSaved().let { it.copy(config = it.config.copy(mode = mode)) }
            val empty = List(Board.HEIGHT - 1) { ".........." }
            assertRestoresAndTicks(saved.copy(boardText = (empty + "###.######").joinToString("\n")))
            assertRejected(saved.copy(boardText = (empty + "###.#####X").joinToString("\n")))
        }
    }

    @Test
    fun restoreRejectsAClearedCountOutsideTheGoal() {
        assertRejected(savedCheese(cleared = -1, junkRowsOnBoard = 0))
        assertRejected(savedCheese(cleared = 20, junkRowsOnBoard = 0))
        assertRestoresAndTicks(savedCheese(cleared = 0, junkRowsOnBoard = 9))
        assertRestoresAndTicks(savedCheese(cleared = 19, junkRowsOnBoard = 1))
    }

    @Test
    fun restoreRejectsMoreJunkRowsThanAreLeft() {
        assertRejected(savedCheese(cleared = 15, junkRowsOnBoard = 6))
        assertRestoresAndTicks(savedCheese(cleared = 15, junkRowsOnBoard = 5))
    }

    @Test
    fun restoreAcceptsZeroStatsOnAGameThatHasLines() {
        assertRestoresAndTicks(validSaved().copy(lines = 12, stats = GameStats()))
    }
}
