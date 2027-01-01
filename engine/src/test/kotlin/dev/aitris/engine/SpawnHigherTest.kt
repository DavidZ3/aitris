package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals

/** A piece that does not fit at its spawn position is tried one and two rows higher (ENGINE.md section 6). */
class SpawnHigherTest {

    private val marathon = GameConfig(seed = 42)
    private val zen = GameConfig(seed = 42, mode = GameMode.ZEN)

    /** A board with the rows of [filled] full but for column 0, and nothing else. */
    private fun filledRows(filled: IntRange): Board = Board.fromText(
        List(filled.last + 1) { if (filled.last - it in filled) ".#########" else ".........." }.joinToString("\n"),
    )

    /** A board that blocks [type] at its spawn position and at the [count] - 1 positions above it. */
    private fun blocking(type: PieceType, count: Int): Board {
        if (count == 0) return Board.empty()
        val bottom = Spawner.spawn(type).cells().minOf { it.y }
        return filledRows(bottom until bottom + count)
    }

    /** A game about to hold, so that [type] comes from the queue onto [board]. */
    private fun aboutToHold(config: GameConfig, type: PieceType, board: Board): Game {
        val base = Game(config).also { it.start() }.save()
        val saved = base.copy(
            boardText = board.toText(rows = Board.HEIGHT),
            active = ActivePiece(PieceType.I, Rotation.SPAWN, 3, -2),
            lowestY = -2,
            preview = listOf(type) + base.preview.drop(1),
        )
        return Game.restore(saved).also { it.resume() }
    }

    @Test
    fun aPieceIsRaisedOnlyAsFarAsItMustBe() {
        for (type in PieceType.entries) {
            for (raise in 0..2) {
                val expected = Spawner.spawn(type).moved(0, raise)

                assertEquals(expected, Spawner.spawnOn(blocking(type, raise), type), "$type raised $raise")
            }
            assertEquals(null, Spawner.spawnOn(blocking(type, 3), type), "$type blocked three times")
        }
    }

    @Test
    fun aHeldPieceFromTheQueueIsRaisedTheSameWay() {
        for (config in listOf(marathon, zen)) {
            for (type in PieceType.entries) {
                for (raise in 0..2) {
                    val game = aboutToHold(config, type, blocking(type, raise))
                    val result = game.tick(0, listOf(Input.Hold))

                    val where = "${config.mode} $type raised $raise"
                    assertEquals(Spawner.spawn(type).moved(0, raise), result.snapshot.active, where)
                    assertEquals(listOf(GameEvent.Held(PieceType.I), GameEvent.Spawned(type)), result.events, where)
                    assertEquals(17 + raise + if (type == PieceType.O) 1 else 0, game.save().lowestY, where)
                }
            }
        }
    }

    @Test
    fun aHeldPieceBlockedAtAllThreePositionsTopsOutOrClearsAZenBoard() {
        for (type in PieceType.entries) {
            val over = aboutToHold(marathon, type, blocking(type, 3)).tick(0, listOf(Input.Hold))
            assertEquals(GameOverReason.BLOCK_OUT, over.snapshot.gameOverReason, "$type")

            val reset = aboutToHold(zen, type, blocking(type, 3)).tick(0, listOf(Input.Hold))
            assertEquals(
                listOf(GameEvent.Held(PieceType.I), GameEvent.BoardReset, GameEvent.Spawned(type)),
                reset.events,
                "$type",
            )
            assertEquals(Spawner.spawn(type), reset.snapshot.active, "$type")
        }
    }

    @Test
    fun thePieceSwappedOutOfTheHoldSlotIsRaisedToo() {
        val base = Game(marathon).also { it.start() }.save()
        val saved = base.copy(
            boardText = blocking(PieceType.T, 2).toText(rows = Board.HEIGHT),
            active = ActivePiece(PieceType.I, Rotation.SPAWN, 3, -2),
            lowestY = -2,
            hold = PieceType.T,
        )
        val game = Game.restore(saved).also { it.resume() }

        val result = game.tick(0, listOf(Input.Hold))

        assertEquals(Spawner.spawn(PieceType.T).moved(0, 2), result.snapshot.active)
    }

    /** The game of the owner's photo (issue #284): the stack reaches row 18 under the spawn position. */
    @Test
    fun theGameOfThePhotoGoesOnAfterTheLongPieceIsDroppedAtTheRightWall() {
        val rows = listOf(
            "....T.....", "...TTT....", "....SS....", "...SS.....", "....OO....", "....OO....", "...IIII...",
            "....SS....", "...SS.....", "....OO....", "....OO....", ".....L....", "...LLL....", "...ZZ.....",
            "....ZZ....", "....T.....", "...TTT....", "...J......", "...JJJ....",
        )
        val game = restoredGame(rows.joinToString("\n"), preview = listOf(PieceType.J, PieceType.O))

        val first = game.tick(0, List(3) { moveRight }.flatten() + Input.HardDrop)

        assertEquals(GameStatus.PLAYING, first.snapshot.status)
        assertEquals(Spawner.spawn(PieceType.J).moved(0, 1), first.snapshot.active)

        val second = game.tick(0, List(4) { moveRight }.flatten() + Input.HardDrop)

        assertEquals(GameStatus.PLAYING, second.snapshot.status)
        assertEquals(
            listOf(Cell(7, 14), Cell(8, 14), Cell(9, 14), Cell(7, 15)),
            second.events.filterIsInstance<GameEvent.PieceLocked>().single().cells,
        )
    }

    @Test
    fun aRaisedPieceThatLocksAboveTheVisibleRowsIsALockOut() {
        val rows = listOf("###....###") + List(2) { ".#########" } + List(19) { ".........." }
        val game = Game(marathon, Board.fromText(rows.joinToString("\n")))
        assertEquals(Spawner.spawn(PieceType.I).moved(0, 2), game.start().snapshot.active)

        val result = game.tick(0, listOf(Input.HardDrop))

        assertEquals(GameEvent.GameOver(GameOverReason.LOCK_OUT), result.events.last())
    }

    @Test
    fun aSavedGameKeepsItsRaisedPiece() {
        val original = Game(marathon, blocking(PieceType.I, 2)).also { it.start() }
        val saved = original.save()
        assertEquals(Spawner.spawn(PieceType.I).moved(0, 2), saved.active)
        assertEquals(19, saved.lowestY)

        val restored = Game.restore(saved).also { it.resume() }

        assertEquals(saved, restored.save())
        val inputs = moveLeft + Input.HardDrop
        assertEquals(original.tick(100, inputs), restored.tick(100, inputs))
    }
}
