package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Junk on the board (ENGINE.md sections 5 and 17). */
class JunkRowsTest {

    @Test
    fun junkIsWrittenAsAnXAndIsNoPiece() {
        val board = Board.fromText("XI........")

        assertEquals(Block.Junk, board[0, 0])
        assertEquals(PieceType.I, board[1, 0])
        assertEquals("XI........", board.toText(rows = 1))
        assertEquals("##........", board.toText(rows = 1, shapeOnly = true))
        assertNotEquals(Board.fromText("#I........"), board)
        assertEquals(Board.fromText("XI........"), board)
    }

    @Test
    fun junkIsInTheWayOfAPieceAndFillsARow() {
        val board = Board.fromText("XXXXXXXXXX\n....X.....")

        assertFalse(board.isFree(4, 0))
        assertTrue(board.isFree(5, 0))
        assertEquals(listOf(1), board.fullRows())
        assertFalse(board.canPlace(ActivePiece(PieceType.O, Rotation.SPAWN, 4, 0)))
    }

    @Test
    fun aRowStaysJunkWhenAPieceFillsItsHole() {
        val open = Board.fromText("IIIIIIIII.\nXXXX.XXXXX\n..........")
        val filled = Board.fromText("IIIIIIIIII\nXXXXTXXXXX\n..........")

        for (board in listOf(open, filled)) {
            assertEquals(listOf(false, true, false), (0..2).map { board.isJunkRow(it) })
            assertEquals(1, board.junkRowCount())
        }
    }

    @Test
    fun junkRowsAreCountedUpToTheTopEdge() {
        val rows = List(Board.HEIGHT) { y -> if (y == 0 || y == Board.HEIGHT - 1) "XXXXXXXXX." else ".........." }

        assertEquals(2, Board.fromText(rows.joinToString("\n")).junkRowCount())
        assertEquals(0, Board.empty().junkRowCount())
    }

    @Test
    fun theBottomHoleIsKnownOnlyWhenTheBottomRowIsJunk() {
        assertEquals(0, Board.fromText("XXX.XXXXXX\n.XXXXXXXXX").bottomJunkHole())
        assertEquals(9, Board.fromText("XXXXXXXXXT").bottomJunkHole())
        assertNull(Board.fromText("XXX.XXXXXX\nIII.IIIIII").bottomJunkHole())
        assertNull(Board.empty().bottomJunkHole())
    }

    @Test
    fun rowsComeInFromBelowOneAfterAnother() {
        val board = Board.fromText(
            """
            ...T......
            XXXXX.XXXX
            """,
        )

        assertEquals(
            Board.fromText(
                """
                ...T......
                XXXXX.XXXX
                .XXXXXXXXX
                XXXXXXXXX.
                XXX.XXXXXX
                """,
            ),
            board.withJunkBelow(listOf(0, 9, 3)),
        )
        assertEquals(board, board.withJunkBelow(emptyList()))
    }

    @Test
    fun whatIsPushedOverTheTopEdgeIsGone() {
        // Cells at y = 39, 38 and 37.
        val board = Board.fromText((listOf("I.........", ".O........", "..T.......") + List(37) { ".........." }).joinToString("\n"))

        val raised = board.withJunkBelow(listOf(4, 6))

        val expected = listOf("..T.......") + List(37) { ".........." } + "XXXX.XXXXX" + "XXXXXX.XXX"
        assertEquals(Board.fromText(expected.joinToString("\n")), raised)
    }
}
