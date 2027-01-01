package dev.aitris.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.test.Test
import kotlin.test.assertEquals

/** The name of the mode on the well (APP.md section 6), over both grounds. */
class ModeNameColorTest {

    @Test
    fun itIsTheChosenStrengthOverTheNormalRowsAndTheDarkOnes() {
        assertNear(Color(0xFF2E334C), DuskPalette.modeName.compositeOver(DuskPalette.wellBackground))
        assertNear(Color(0xFF2C3149), DuskPalette.modeName.compositeOver(DuskPalette.bufferBackground))
        assertEquals(0.55f, DuskPalette.modeName.alpha, 0.01f)
    }

    private fun assertNear(expected: Color, actual: Color) {
        val message = "expected $expected, was $actual"
        assertEquals(expected.red, actual.red, TOLERANCE, message)
        assertEquals(expected.green, actual.green, TOLERANCE, message)
        assertEquals(expected.blue, actual.blue, TOLERANCE, message)
    }

    private companion object {
        const val TOLERANCE = 2.5f / 255
    }
}
