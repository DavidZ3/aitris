package dev.aitris.game

import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.DuskPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** At 2 px per dp, a column of 48 dp. */
private const val DENSITY = 2f
private const val WIDTH = 96f

/** The parts of the column in dp: the first is 56 high, each of the four below it 42. */
private val PARTS = listOf(0f to 56f, 56f to 98f, 98f to 140f, 140f to 182f, 182f to 224f)

/** Where the pieces of the column beside the board are, and how large (APP.md section 6). */
class NextColumnTest {

    /** The blocks of one piece: their size and the box around them, in dp. */
    private data class Drawn(val cell: Float, val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
    }

    private fun drawn(next: List<PieceType>): List<Drawn> =
        nextColumnBlocks(next, WIDTH, DENSITY, DuskPalette).chunked(4).map { blocks ->
            val cell = blocks.first().cellSize
            assertTrue("one size for one piece", blocks.all { it.cellSize == cell })
            Drawn(
                cell / DENSITY,
                blocks.minOf { it.origin.x } / DENSITY,
                blocks.minOf { it.origin.y } / DENSITY,
                (blocks.maxOf { it.origin.x } + cell) / DENSITY,
                (blocks.maxOf { it.origin.y } + cell) / DENSITY,
            )
        }

    @Test
    fun eachPieceIsSizedByItsOwnWidthAndTheFirstIsLarger() {
        val first = PieceType.entries.associateWith { drawn(listOf(it)).single().cell }
        val later = PieceType.entries.associateWith { drawn(listOf(it, it))[1].cell }

        for (type in PieceType.entries) {
            assertEquals("first $type", if (type == PieceType.I) 10.5f else 14f, first.getValue(type), 0.01f)
            assertEquals("later $type", if (type == PieceType.I) 10f else 12f, later.getValue(type), 0.01f)
        }
    }

    @Test
    fun everyPieceIsCenteredInItsPartAndClearOfTheFrameAndItsNeighbours() {
        for (type in PieceType.entries) {
            val pieces = drawn(List(5) { type })
            assertEquals(5, pieces.size)
            pieces.zip(PARTS).forEach { (piece, part) ->
                val (top, bottom) = part
                assertEquals("$type across", 24f, (piece.left + piece.right) / 2, 0.01f)
                assertEquals("$type down", (top + bottom) / 2, (piece.top + piece.bottom) / 2, 0.01f)
                assertTrue("$type is wider than the column allows: ${piece.width}", piece.width <= 42.01f)
                assertTrue("$type nearly fills its part: $piece in $part", piece.top - top >= 8f && bottom - piece.bottom >= 8f)
            }
        }
    }

    @Test
    fun theFirstFivePiecesAreDrawnInOrderFromTheTopInTheirColors() {
        val next = listOf(PieceType.T, PieceType.I, PieceType.O, PieceType.S, PieceType.Z, PieceType.L, PieceType.J)

        val blocks = nextColumnBlocks(next, WIDTH, DENSITY, DuskPalette)

        assertEquals(20, blocks.size)
        val colors = blocks.chunked(4).map { piece -> piece.map { it.color }.distinct().single() }
        assertEquals(next.take(5).map { DuskPalette.pieces.getValue(it) }, colors)
        val tops = blocks.chunked(4).map { piece -> piece.minOf { it.origin.y } }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun aShortOrEmptyListDrawsWhatThereIs() {
        assertEquals(8, nextColumnBlocks(listOf(PieceType.J, PieceType.O), WIDTH, DENSITY, DuskPalette).size)
        assertTrue(nextColumnBlocks(emptyList(), WIDTH, DENSITY, DuskPalette).isEmpty())
    }
}
