package dev.aitris.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Material colors that come from the palette (ADR 0025). */
class MaterialColorsTest {

    @Test
    fun eachMaterialColorComesFromItsOwnPaletteColor() {
        val palette = DuskPalette.copy(
            button = Color.Red,
            buttonText = Color.Green,
            text = Color.Blue,
            textMuted = Color.Yellow,
        )

        val colors = materialColors(palette)

        assertEquals(Color.Red, colors.primary)
        assertEquals(Color.Green, colors.onPrimary)
        assertEquals(Color.Blue, colors.onSurface)
        assertEquals(Color.Yellow, colors.onSurfaceVariant)
    }

    /** The buttons had Material's own colors before the palette did, and look the same with it. */
    @Test
    fun duskKeepsTheButtonsOfMaterial() {
        val material = darkColorScheme()

        assertEquals(material.primary, materialColors(DuskPalette).primary)
        assertEquals(material.onPrimary, materialColors(DuskPalette).onPrimary)
    }
}
