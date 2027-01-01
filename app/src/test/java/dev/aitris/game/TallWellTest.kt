package dev.aitris.game

import androidx.compose.ui.geometry.Offset
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Board
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.DuskPalette
import kotlin.test.Test
import kotlin.test.assertEquals

private const val CELL = 10f
private const val TALL = 22

/** A well that shows the two rows above the visible ones (APP.md section 6). */
class TallWellTest {

    /** An upright I that reaches over the top of the well. */
    private val upright = ActivePiece(PieceType.I, Rotation.RIGHT, x = 3, y = 19)

    private val rowsOfUpright = upright.cells().map { it.y }.sorted()


    /** One block in each of the rows 19 to 22 of column 0, the floor being row 0. */
    private val tower = Board.fromText(List(23) { if (it < 4) "I........." else ".........." }.joinToString("\n"))

    private fun cells(active: ActivePiece?, board: Board, rows: Int) =
        visibleCells(WellState(board, active, null), CELL, DuskPalette, showGhost = true, rows = rows)

    @Test
    fun lockedBlocksAreDrawnUpToRowTwentyOneAndNoHigher() {
        val tops = cells(null, tower, TALL).map { it.origin }

        // Row 19 is the third row from the top of 22, row 21 the first, row 22 is not drawn.
        assertEquals(listOf(Offset(0f, 2 * CELL), Offset(0f, CELL), Offset(0f, 0f)), tops)
        assertEquals(listOf(Offset(0f, 0f)), cells(null, tower, Board.VISIBLE_HEIGHT).map { it.origin })
    }

    @Test
    fun theFallingPieceIsCutAtTheTopOfTheWell() {
        val drawn = cells(upright, Board.empty(), TALL).map { it.origin.y }.sorted()
        val expected = rowsOfUpright.filter { it < TALL }.map { (TALL - 1 - it) * CELL }.sorted()

        assertEquals(expected, drawn)
    }

    @Test
    fun theGhostReachesTheRowsAbove() {
        val ghost = upright.copy(y = upright.y - 1)
        val active = upright.copy(y = upright.y + 10)
        val drawn = ghostCells(WellState(Board.empty(), active, ghost), true, CELL, DuskPalette, TALL)

        assertEquals(ghost.cells().count { it.y < TALL }, drawn.size)
    }

    @Test
    fun aClearedRowAboveTheLineFlashes() {
        val flash = lineFlashFor(listOf(19, 20, 21, 22))

        assertEquals(listOf(2 * CELL, CELL, 0f), flashRows(flash, 0f, CELL, TALL).map { it.top })
        assertEquals(listOf(0f), flashRows(flash, 0f, CELL).map { it.top })
    }
}
