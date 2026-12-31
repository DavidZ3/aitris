package dev.stackfall.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Plays whole T-spins through [Game] (ENGINE.md section 16). */
class TSpinGameTest {

    /** A seed whose first piece is a T, found deterministically. */
    private val seed: Long = (1L..500L).first { s ->
        Game(GameConfig(seed = s)).start().snapshot.active?.type == PieceType.T
    }

    /** Pillars at x = 3, 5, 7 on row 1 over a solid floor, plus floating blocks at (3,3) and (7,3). */
    private val pillars = """
        ...#...#..
        ..........
        ...#.#.#..
        #########.
    """.trimIndent()

    /** A column of blocks left of a falling T RIGHT: at (3,0) its corners A, C and D are filled, so it is a mini T-spin. */
    private val fallSlot = """
        ...#......
        ..........
        ...#.#....
    """.trimIndent()

    /** The same as [pillars], with blockers at (2,2) and (6,2) so a T at SPAWN (3,1) cannot move sideways. */
    private val pillarsWithBlockers = """
        ...#...#..
        ..#...#...
        ...#.#.#..
        #########.
    """.trimIndent()

    /** A T-spin double slot: T REVERSE at (3,0) fills the hole of rows 0 and 1, with an overhang at (3,2). */
    private val doubleSlot = """
        ...#......
        ###...####
        ####.#####
    """.trimIndent()

    /** Kick test 4 slot: SPAWN (4,2) rotates clockwise to RIGHT (3,0) only through kick test 4. */
    private val kickFourSlot = """
        ....#.....
        ..........
        ...#.#....
        ..........
        ...#......
    """.trimIndent()

    private fun newGame(board: String): Game {
        val game = Game(GameConfig(seed = seed), Board.fromText(board))
        game.start()
        return game
    }

    private fun Game.send(vararg inputs: Input, ms: Long = 0): TickResult = tick(ms, inputs.toList())

    private fun Game.active(): ActivePiece = assertNotNull(snapshot().active)

    /** Moves the spawned T from x = 3 to [x] with single steps. */
    private fun Game.moveTo(x: Int) {
        while (active().x != x) {
            val input = if (active().x < x) Input.MoveRightPressed to Input.MoveRightReleased
            else Input.MoveLeftPressed to Input.MoveLeftReleased
            send(input.first, input.second)
        }
    }

    /** Spawned T rotated clockwise in the air: RIGHT (3,17), last action a rotation. */
    private fun Game.rotateInTheAir() {
        send(Input.RotateCw)
        assertEquals(ActivePiece(PieceType.T, Rotation.RIGHT, 3, 17), active())
    }

    /** Rotates the spawned T into RIGHT (3,17), soft drops it into the pit at x = 3 and rotates it back to SPAWN (3,1). */
    private fun Game.restInPillarsAsSpawn() {
        send(Input.RotateCw)
        send(Input.SoftDropPressed, ms = 900)
        send(Input.SoftDropReleased)
        assertEquals(ActivePiece(PieceType.T, Rotation.RIGHT, 3, 1), active())
        send(Input.RotateCcw)
        assertEquals(ActivePiece(PieceType.T, Rotation.SPAWN, 3, 1), active())
    }

    private fun TickResult.tSpins() = events.filterIsInstance<GameEvent.TSpin>()

    @Test
    fun theFixtureSeedStartsWithAT() {
        assertEquals(PieceType.T, newGame(pillars).active().type)
    }

    @Test
    fun tSpinDoubleIntoASlotScoresAndEmitsEventsInOrder() {
        val game = newGame(doubleSlot)
        game.send(Input.RotateCw)
        game.send(Input.SoftDropPressed, ms = 900)
        game.send(Input.SoftDropReleased)
        assertEquals(ActivePiece(PieceType.T, Rotation.RIGHT, 3, 0), game.active())
        game.send(Input.RotateCw)
        assertEquals(ActivePiece(PieceType.T, Rotation.REVERSE, 3, 0), game.active())

        val result = game.send(Input.HardDrop)

        val events = result.events
        assertEquals(GameEvent.HardDropped(0), events[0])
        assertTrue(events[1] is GameEvent.PieceLocked)
        val tSpin = events[2] as GameEvent.TSpin
        assertEquals(TSpinKind.FULL, tSpin.kind)
        assertEquals(2, tSpin.lines)
        assertEquals(GameEvent.LinesCleared(listOf(0, 1), 1200, 0, false), events[3])
        assertTrue(events[4] is GameEvent.Spawned)
        assertEquals(17L + 1200L, result.snapshot.score)
    }

    @Test
    fun miniTSpinWithNoLinesScoresOneHundredAndHasNoLinesClearedEvent() {
        val game = newGame(pillars)
        game.restInPillarsAsSpawn()
        val scoreBefore = game.snapshot().score

        val result = game.send(Input.HardDrop)

        assertEquals(GameEvent.HardDropped(0), result.events[0])
        assertTrue(result.events[1] is GameEvent.PieceLocked)
        assertEquals(GameEvent.TSpin(TSpinKind.MINI, 0), result.events[2])
        assertTrue(result.events[3] is GameEvent.Spawned)
        assertEquals(4, result.events.size)
        assertEquals(scoreBefore + 100, result.snapshot.score)
    }

    @Test
    fun fullTSpinThroughKickTestFourScoresFourHundred() {
        val game = newGame(kickFourSlot)
        game.moveTo(5)
        game.send(Input.SoftDropPressed, ms = 900)
        game.send(Input.SoftDropReleased)
        game.moveTo(4)
        assertEquals(ActivePiece(PieceType.T, Rotation.SPAWN, 4, 2), game.active())
        val board = Board.fromText(kickFourSlot)
        assertEquals(4, Rotator.rotateWithKick(board, game.active(), clockwise = true)?.second)
        game.send(Input.RotateCw)
        assertEquals(ActivePiece(PieceType.T, Rotation.RIGHT, 3, 0), game.active())
        val scoreBefore = game.snapshot().score

        val result = game.send(Input.HardDrop)

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.FULL, 0)), result.tSpins())
        assertEquals(scoreBefore + 400, result.snapshot.score)
    }

    @Test
    fun lockDelayExpiringAfterARotationIsStillATSpin() {
        val game = newGame(pillars)
        game.restInPillarsAsSpawn()

        assertEquals(emptyList(), game.send(ms = 499).tSpins())
        val result = game.send(ms = 1)

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.MINI, 0)), result.tSpins())
        assertTrue(result.events.none { it is GameEvent.HardDropped })
    }

    @Test
    fun pressingAndReleasingSoftDropWithoutMovingKeepsTheTSpin() {
        val game = newGame(pillars)
        game.restInPillarsAsSpawn()
        game.send(Input.SoftDropPressed)
        game.send(Input.SoftDropReleased)

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.MINI, 0)), game.send(Input.HardDrop).tSpins())
    }

    @Test
    fun aBlockedMoveAfterTheRotationKeepsTheTSpin() {
        val game = newGame(pillarsWithBlockers)
        game.restInPillarsAsSpawn()
        val moves = game.send(Input.MoveLeftPressed, Input.MoveLeftReleased, Input.MoveRightPressed, Input.MoveRightReleased)

        assertTrue(moves.events.none { it == GameEvent.Moved })
        assertEquals(listOf(GameEvent.TSpin(TSpinKind.MINI, 0)), game.send(Input.HardDrop).tSpins())
    }

    @Test
    fun aSuccessfulMoveAfterTheRotationDisqualifiesEvenWhenTheNewSpotIsATSpinShape() {
        val game = newGame(pillars)
        game.restInPillarsAsSpawn()
        game.moveTo(5)
        assertEquals(ActivePiece(PieceType.T, Rotation.SPAWN, 5, 1), game.active())
        val board = Board.fromText(pillars)
        assertEquals(TSpinKind.MINI, TSpinDetector.detect(board, game.active(), lastActionWasRotation = true, lastKickIndex = 0))

        val result = game.send(Input.HardDrop)

        assertEquals(emptyList(), result.tSpins())
        assertTrue(result.events.any { it is GameEvent.PieceLocked })
    }

    @Test
    fun autoRepeatStepsAfterTheRotationDisqualify() {
        val game = newGame(pillars)
        game.restInPillarsAsSpawn()
        game.send(Input.MoveRightPressed, ms = 400)
        game.send(Input.MoveRightReleased)
        assertEquals(ActivePiece(PieceType.T, Rotation.SPAWN, 5, 1), game.active())

        assertEquals(emptyList(), game.send(Input.HardDrop).tSpins())
    }

    @Test
    fun softDropRowsAfterTheRotationDisqualify() {
        val game = newGame(fallSlot)
        game.rotateInTheAir()
        game.send(Input.SoftDropPressed, ms = 900)
        game.send(Input.SoftDropReleased)
        assertEquals(ActivePiece(PieceType.T, Rotation.RIGHT, 3, 0), game.active())

        val result = game.send(ms = 500)

        assertEquals(emptyList(), result.tSpins())
        assertTrue(result.events.any { it is GameEvent.PieceLocked })
    }

    @Test
    fun gravityRowsAfterTheRotationDisqualify() {
        val game = newGame(fallSlot)
        game.rotateInTheAir()
        game.send(ms = 17000)
        assertEquals(ActivePiece(PieceType.T, Rotation.RIGHT, 3, 0), game.active())
        assertEquals(emptyList(), game.send(ms = 498).events)

        val result = game.send(ms = 1)

        assertEquals(emptyList(), result.tSpins())
        assertTrue(result.events.any { it is GameEvent.PieceLocked })
    }

    @Test
    fun aHardDropOfSeveralRowsAfterTheRotationDisqualifiesEvenIntoATSpinShape() {
        val game = newGame(fallSlot)
        game.rotateInTheAir()

        val result = game.send(Input.HardDrop)

        assertEquals(GameEvent.HardDropped(17), result.events[0])
        assertEquals(emptyList(), result.tSpins())
        val locked = result.events.filterIsInstance<GameEvent.PieceLocked>().single()
        assertEquals(setOf(Cell(4, 0), Cell(4, 1), Cell(5, 1), Cell(4, 2)), locked.cells.toSet())
    }

    @Test
    fun theSameFallSlotIsATSpinWhenTheRotationHappensLast() {
        val game = newGame(fallSlot)
        game.rotateInTheAir()
        game.send(Input.SoftDropPressed, ms = 900)
        game.send(Input.SoftDropReleased)
        game.send(Input.RotateCcw)
        game.send(Input.RotateCw)
        assertEquals(ActivePiece(PieceType.T, Rotation.RIGHT, 3, 0), game.active())

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.MINI, 0)), game.send(Input.HardDrop).tSpins())
    }

    @Test
    fun aTPieceLockedWithoutAnyRotationIsNotATSpin() {
        val game = newGame(pillars)
        game.send(Input.SoftDropPressed, ms = 900)

        val result = game.send(Input.HardDrop)

        assertEquals(emptyList(), result.tSpins())
    }

    @Test
    fun aTFromHoldIsNotATSpinJustBecauseThePreviousPieceRotated() {
        // Stack: floating blocks at (3,17), (5,17) and (3,19) give a T at its spawn three filled corners
        // (A, C, D) and rest it on (3,17). The first piece is an S that kicks (test 3) to rotate; holding
        // it spawns the T with whatever the rotation state was. Only a spawn that resets it avoids a T-spin.
        val spawnSlot = List(Board.HEIGHT) { y ->
            when (y) {
                19 -> "...#......"
                17 -> "...#.#...."
                else -> ".........."
            }
        }.reversed().joinToString("\n")
        val sThenT = (1L..5000L).first { s ->
            val first = Game(GameConfig(seed = s)).start().snapshot
            first.active?.type == PieceType.S && first.next.first() == PieceType.T
        }
        val game = Game(GameConfig(seed = sThenT), Board.fromText(spawnSlot))
        game.start()
        game.send(Input.RotateCw)
        assertEquals(ActivePiece(PieceType.S, Rotation.RIGHT, 3, 15), game.active())

        game.send(Input.Hold)
        assertEquals(ActivePiece(PieceType.T, Rotation.SPAWN, 3, 17), game.active())
        val held = game.save()
        assertFalse(held.lastActionWasRotation)
        assertEquals(0, held.lastKickIndex)
        val result = game.send(Input.HardDrop)

        assertEquals(GameEvent.HardDropped(0), result.events[0])
        assertEquals(emptyList(), result.tSpins())
    }

    /** Rows 0..7 filled except column 9 (so no row is full) and the cells of [pieces]. */
    private fun solidExcept(vararg pieces: ActivePiece): String {
        val free = pieces.flatMap { it.cells() }.toSet()
        return (Board.HEIGHT - 1 downTo 0).joinToString("\n") { y ->
            String(CharArray(Board.WIDTH) { x -> if (y < 8 && x < 9 && Cell(x, y) !in free) '#' else '.' })
        }
    }

    /**
     * A PLAYING game with instant auto-repeat (arrMs = 0) holding [piece] on [boardText], last action a
     * rotation that used [kickIndex].
     */
    private fun rotatedOn(boardText: String, piece: ActivePiece, kickIndex: Int = 0, holdAvailable: Boolean = true): Game {
        val game = newGame(pillars)
        game.pause()
        val original = game.save()
        val saved = original.copy(
            config = original.config.copy(arrMs = 0),
            boardText = boardText,
            active = piece,
            holdAvailable = holdAvailable,
            lowestY = piece.y,
            lastActionWasRotation = true,
            lastKickIndex = kickIndex,
        )
        return Game.restore(saved).also { it.resume() }
    }

    /** A T at SPAWN (3,1) that cannot move or rotate: locking it now is a full T-spin. */
    private fun walledIn(kickIndex: Int = 0, holdAvailable: Boolean = true): Game {
        val piece = ActivePiece(PieceType.T, Rotation.SPAWN, 3, 1)
        return rotatedOn(solidExcept(piece), piece, kickIndex, holdAvailable)
    }

    @Test
    fun theKickIndexIsThatOfTheLatestRotationEvenWhenItIsZero() {
        val game = newGame(fallSlot)
        game.rotateInTheAir()
        game.send(Input.SoftDropPressed, ms = 900)
        game.send(Input.SoftDropReleased)
        game.pause()
        val restored = Game.restore(game.save().copy(lastKickIndex = 4))
        restored.resume()

        restored.send(Input.RotateCcw, Input.RotateCw)

        assertEquals(0, restored.save().lastKickIndex)
        assertEquals(listOf(GameEvent.TSpin(TSpinKind.MINI, 0)), restored.send(Input.HardDrop).tSpins())
    }

    @Test
    fun aRotationThatDoesNotFitKeepsTheFlagAndTheKickIndex() {
        val game = walledIn(kickIndex = 3)

        assertEquals(emptyList(), game.send(Input.RotateCw, Input.RotateCcw).events)

        assertTrue(game.save().lastActionWasRotation)
        assertEquals(3, game.save().lastKickIndex)
        assertEquals(listOf(GameEvent.TSpin(TSpinKind.FULL, 0)), game.send(Input.HardDrop).tSpins())
    }

    @Test
    fun anInstantSlideThatCannotMoveKeepsTheTSpin() {
        val game = walledIn()

        assertEquals(emptyList(), game.send(Input.MoveLeftPressed, ms = 400).events)
        game.send(Input.MoveLeftReleased)

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.FULL, 0)), game.send(Input.HardDrop).tSpins())
    }

    @Test
    fun anInstantSlideThatMovesClearsTheRotationFlag() {
        val game = Game(GameConfig(seed = seed, arrMs = 0))
        game.start()
        // The press steps once; the rotation comes after it, so only the slide at DAS can clear the flag.
        game.send(Input.MoveRightPressed)
        game.send(Input.RotateCw)
        val rotatedAt = game.active()
        assertTrue(game.save().lastActionWasRotation)

        game.send(ms = game.config.dasMs.toLong())

        assertTrue(game.active().x > rotatedAt.x)
        assertEquals(rotatedAt.y, game.active().y)
        assertFalse(game.save().lastActionWasRotation)
    }

    @Test
    fun aHardDropOfOneRowClearsTheRotationFlag() {
        val resting = ActivePiece(PieceType.T, Rotation.RIGHT, 3, 1)
        val raised = ActivePiece(PieceType.T, Rotation.RIGHT, 3, 2)
        val board = solidExcept(resting, raised)
        assertEquals(TSpinKind.MINI, TSpinDetector.detect(Board.fromText(board), resting, true, 0))
        val game = rotatedOn(board, raised)

        val result = game.send(Input.HardDrop)

        assertEquals(GameEvent.HardDropped(1), result.events[0])
        assertEquals(emptyList(), result.tSpins())
    }

    @Test
    fun aRefusedHoldKeepsTheTSpin() {
        val game = walledIn(holdAvailable = false)

        assertEquals(emptyList(), game.send(Input.Hold).events)

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.FULL, 0)), game.send(Input.HardDrop).tSpins())
    }

    @Test
    fun thePieceSpawnedAfterALockStartsWithNoRotationAndKickZero() {
        val game = walledIn(kickIndex = 3)

        val result = game.send(Input.HardDrop)

        assertTrue(result.events.last() is GameEvent.Spawned)
        game.pause()
        assertFalse(game.save().lastActionWasRotation)
        assertEquals(0, game.save().lastKickIndex)
    }

    @Test
    fun restoredGameKeepsTheRotationAndKickIndexSoTheTSpinSurvives() {
        val game = newGame(kickFourSlot)
        game.moveTo(5)
        game.send(Input.SoftDropPressed, ms = 900)
        game.send(Input.SoftDropReleased)
        game.moveTo(4)
        game.send(Input.RotateCw)
        game.pause()
        val saved = game.save()
        assertTrue(saved.lastActionWasRotation)
        assertEquals(4, saved.lastKickIndex)

        val restored = Game.restore(saved)
        restored.resume()

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.FULL, 0)), restored.send(Input.HardDrop).tSpins())
    }
}
