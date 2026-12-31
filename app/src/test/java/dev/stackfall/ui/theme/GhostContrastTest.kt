package dev.stackfall.ui.theme

import androidx.compose.ui.graphics.Color
import dev.stackfall.engine.PieceType
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The landing ghost of every piece can be seen in the well (APP.md section 4). The contrast formula
 * is the one of WCAG, written out here rather than taken from the code under test.
 */
class GhostContrastTest {

    private val well = DuskPalette.wellBackground

    @Test
    fun everyGhostStandsOutThreeToOneFromTheWell() {
        for (type in PieceType.entries) {
            val contrast = contrastOnWell(DuskPalette.ghosts.getValue(type))
            assertTrue(contrast >= 3.0, "ghost of $type: $contrast to 1")
        }
    }

    /** The ghost is the piece's colour, only more or less see-through. */
    @Test
    fun everyGhostKeepsTheColourOfItsPiece() {
        for (type in PieceType.entries) {
            val ghost = DuskPalette.ghosts.getValue(type)
            assertEquals(DuskPalette.pieces.getValue(type), ghost.copy(alpha = 1f), "ghost of $type")
        }
    }

    @Test
    fun aGhostThatWasBrightEnoughStaysHalfSeeThrough() {
        for (type in listOf(PieceType.I, PieceType.O, PieceType.S)) {
            assertEquals(DuskPalette.pieces.getValue(type).copy(alpha = 0.5f), DuskPalette.ghosts.getValue(type))
        }
    }

    /** A dark piece gets no more than it needs: a little less would be under 3 to 1. */
    @Test
    fun aDarkGhostIsOnlyAsBrightAsItNeedsToBe() {
        for (type in listOf(PieceType.Z, PieceType.J, PieceType.L)) {
            val ghost = DuskPalette.ghosts.getValue(type)
            assertTrue(ghost.alpha > 0.5f && ghost.alpha < 1f, "alpha of $type: ${ghost.alpha}")
            val fainter = ghost.copy(alpha = ghost.alpha - 0.02f)
            assertTrue(contrastOnWell(fainter) < 3.0, "ghost of $type is brighter than needed")
        }
    }

    @Test
    fun theGhostsAreWorkedOutOnce() {
        assertTrue(DuskPalette.ghosts === DuskPalette.ghosts)
    }

    /** The contrast of [colour], drawn over the well, against the well. */
    private fun contrastOnWell(colour: Color): Double {
        fun mix(top: Float, bottom: Float) = top * colour.alpha + bottom * (1f - colour.alpha)
        val drawn = luminance(mix(colour.red, well.red), mix(colour.green, well.green), mix(colour.blue, well.blue))
        val behind = luminance(well.red, well.green, well.blue)
        return (maxOf(drawn, behind) + 0.05) / (minOf(drawn, behind) + 0.05)
    }

    private fun luminance(red: Float, green: Float, blue: Float): Double {
        fun linear(channel: Float): Double =
            if (channel <= 0.04045f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
    }
}
