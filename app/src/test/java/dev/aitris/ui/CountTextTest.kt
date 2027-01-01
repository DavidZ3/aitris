package dev.aitris.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class CountTextTest {

    @Test
    fun onlyOneLineIsSingular() {
        assertEquals("0 lines", linesText(0))
        assertEquals("1 line", linesText(1))
        assertEquals("2 lines", linesText(2))
        assertEquals("11 lines", linesText(11))
        assertEquals("21 lines", linesText(21))
    }

    @Test
    fun onlyOnePieceIsSingular() {
        assertEquals("0 pieces", piecesText(0))
        assertEquals("1 piece", piecesText(1))
        assertEquals("2 pieces", piecesText(2))
        assertEquals("474 pieces", piecesText(474))
    }
}
