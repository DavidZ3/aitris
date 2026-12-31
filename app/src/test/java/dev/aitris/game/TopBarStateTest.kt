package dev.stackfall.game

import dev.stackfall.engine.ActivePiece
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.PieceType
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
