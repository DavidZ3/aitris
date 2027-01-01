package dev.aitris.game

import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.PieceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** What the top bar takes from a snapshot. */
class TopBarStateTest {

    private val game = Game(GameConfig(seed = 1L)).apply { start() }

    private val snapshot: GameSnapshot = game.snapshot().copy(
        hold = PieceType.J,
        holdAvailable = false,
        next = listOf(PieceType.I, PieceType.O, PieceType.T, PieceType.S, PieceType.Z),
        score = 1234L,
        level = 5,
        lines = 42,
    )

    @Test
    fun takesEveryFieldAndOnlyTheShownNextPieces() {
        val expected = TopBarState(
            hold = PieceType.J,
            holdAvailable = false,
            next = listOf(PieceType.I, PieceType.O, PieceType.T),
            score = 1234L,
            level = 5,
            lines = 42,
            mode = GameMode.MARATHON,
        )

        assertEquals(expected, snapshot.toTopBarState())
    }

    @Test
    fun takesAnEmptyHoldAndAShortNextList() {
        val state = snapshot.copy(hold = null, holdAvailable = true, next = listOf(PieceType.L)).toTopBarState()

        assertEquals(null, state.hold)
        assertEquals(true, state.holdAvailable)
        assertEquals(listOf(PieceType.L), state.next)
    }

    @Test
    fun takesTheMode() {
        for (mode in GameMode.entries) {
            assertEquals(mode, snapshot.copy(mode = mode).toTopBarState().mode)
        }
    }

    @Test
    fun takesTheLinesLeft() {
        for (linesLeft in listOf(null, 0, 7)) {
            assertEquals(linesLeft, snapshot.copy(linesLeft = linesLeft).toTopBarState().linesLeft)
        }
    }

    @Test
    fun whatChangesWhileAPieceFallsIsNotPartOfIt() {
        val active: ActivePiece = checkNotNull(snapshot.active)
        val later = snapshot.copy(
            elapsedMs = snapshot.elapsedMs + 16,
            active = active.copy(y = active.y - 1),
            ghost = null,
        )
        assertNotEquals(snapshot, later)

        assertEquals(snapshot.toTopBarState(), later.toTopBarState())
    }

    @Test
    fun aPieceThatIsNotShownYetIsNotPartOfIt() {
        val later = snapshot.copy(next = snapshot.next.dropLast(1) + PieceType.L)

        assertEquals(snapshot.toTopBarState(), later.toTopBarState())
    }
}
