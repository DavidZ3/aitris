package dev.aitris.ui.theme

import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertTrue

/** The version in the corner of the menu (APP.md section 11). */
class VersionColorTest {

    @Test
    fun itIsFaintButCanBeRead() {
        val palette = DuskPalette
        val contrast = (palette.version.luminance() + 0.05f) / (palette.background.luminance() + 0.05f)

        assertTrue(contrast in 1.6f..2.4f, "contrast to the background is $contrast")
    }
}
