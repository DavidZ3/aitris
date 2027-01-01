package dev.aitris.game

import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.PieceType
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which next pieces stand beside the board, and in what order. */
class NextListTest {

    private val snapshot = Game(GameConfig(seed = 1L)).apply { start() }.snapshot()

    @Test
    fun theFirstFiveInTheOrderTheyCome() {
        val next = listOf(PieceType.T, PieceType.I, PieceType.O, PieceType.S, PieceType.Z, PieceType.L, PieceType.J)

        assertEquals(
            listOf(PieceType.T, PieceType.I, PieceType.O, PieceType.S, PieceType.Z),
            snapshot.copy(next = next).toNextList(),
        )
    }

    @Test
    fun aGameHasFiveToShow() {
        assertEquals(5, snapshot.toNextList().size)
        assertEquals(snapshot.next.take(5), snapshot.toNextList())
    }

    @Test
    fun aShortListIsKeptAsItIs() {
        assertEquals(listOf(PieceType.L), snapshot.copy(next = listOf(PieceType.L)).toNextList())
    }

    /** What the screen compares to decide whether to draw the pieces again. */
    @Test
    fun whatChangesWhileAPieceFallsIsNotPartOfIt() {
        val active = checkNotNull(snapshot.active)
        val later = snapshot.copy(elapsedMs = snapshot.elapsedMs + 16, active = active.copy(y = active.y - 1))

        assertEquals(snapshot.toNextList(), later.toNextList())
    }
}
