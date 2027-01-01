package dev.aitris.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import dev.aitris.engine.PieceType
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What every theme must fulfil to be playable. The limits and the reason for each are in ADR 0025.
 * Every test but the first takes a palette just past one limit, and that limit alone must find it.
 */
class PaletteLimitsTest {

    /** Every palette of the app. A new theme goes in here. */
    private val palettes = mapOf("Dusk" to DuskPalette)

    /** As light as a theme can be: on this grey, white and black both have 4.5 to 1. */
    private val lightest = Palette(
        background = Color(0xFF767676),
        wellBackground = Color(0xFF767676),
        gridLine = Color.Black,
        wellBorder = Color.Black,
        text = Color.Black,
        textMuted = Color.Black,
        accent = Color.Black,
        button = Color.Black,
        buttonText = Color.White,
        pieces = mapOf(
            PieceType.I to Color(0xFF00FFFF),
            PieceType.O to Color(0xFFFFFF00),
            PieceType.T to Color(0xFF0000A0),
            PieceType.S to Color(0xFF00FF00),
            PieceType.Z to Color(0xFF500000),
            PieceType.J to Color.Black,
            PieceType.L to Color.White,
        ),
        junk = Color(0xFF003000),
    )

    @Test
    fun everyPaletteKeepsEveryLimit() {
        for ((name, palette) in palettes) assertEquals(emptyList(), brokenLimits(palette), name)
    }

    @Test
    fun aPieceTooDarkForTheWellIsFound() {
        // 2.9 to 1
        val dark = DuskPalette.pieces + (PieceType.J to Color(0xFF205AE6))
        assertEquals(listOf("J on the well"), brokenLimits(DuskPalette.copy(pieces = dark)))
    }

    @Test
    fun junkTooDarkForTheWellIsFound() {
        // 2.8 to 1
        assertEquals(listOf("junk on the well"), brokenLimits(DuskPalette.copy(junk = Color(0xFF646464))))
    }

    @Test
    fun aTextTooDarkForTheBackgroundIsFound() {
        // 4.2 to 1, which would do for a shape
        val dim = Color(0xFF787878)
        // The well is black here, so that the text can still be read on it.
        val dimText = DuskPalette.copy(text = dim, wellBackground = Color.Black)
        assertEquals(listOf("text on the background"), brokenLimits(dimText))
        assertEquals(listOf("textMuted on the background"), brokenLimits(DuskPalette.copy(textMuted = dim)))
        assertEquals(listOf("accent on the background"), brokenLimits(DuskPalette.copy(accent = dim)))
    }

    /** The number of the countdown lies over the well. */
    @Test
    fun aTextTooDarkForTheWellIsFound() {
        // 4.3 to 1 on the well, 4.7 to 1 on the background
        assertEquals(listOf("text on the well"), brokenLimits(DuskPalette.copy(text = Color(0xFF808080))))
    }

    /** The label of "Back" has the color of the buttons. A white label on them does not help it. */
    @Test
    fun aButtonColorTooDarkForTheLabelOfATextButtonIsFound() {
        // 3.9 to 1 on the background
        val palette = DuskPalette.copy(button = Color(0xFF7A68AA), buttonText = Color.White)
        assertEquals(listOf("button on the background"), brokenLimits(palette))
    }

    @Test
    fun aButtonLabelTooCloseToItsButtonIsFound() {
        // 4.2 to 1
        assertEquals(listOf("buttonText on button"), brokenLimits(DuskPalette.copy(buttonText = Color(0xFF604C90))))
    }

    @Test
    fun aLighterBackgroundOrWellIsFound() {
        val lighter = Color(0xFF7C7C7C)
        assertEquals(emptyList(), brokenLimits(lightest))
        assertEquals(listOf("white on the background"), brokenLimits(lightest.copy(background = lighter)))
        assertEquals(listOf("white on the well"), brokenLimits(lightest.copy(wellBackground = lighter)))
    }

    @Test
    fun twoPiecesTooMuchAlikeAreFound() {
        // 0.14 apart
        val alike = DuskPalette.pieces + (PieceType.S to Color(0xFF68F000))
        assertEquals(listOf("O and S"), brokenLimits(DuskPalette.copy(pieces = alike)))
    }

    @Test
    fun junkTooMuchLikeAPieceIsFound() {
        // 0.14 from L
        assertEquals(listOf("L and junk"), brokenLimits(DuskPalette.copy(junk = Color(0xFFA89878))))
    }

    /** The limits that [palette] does not keep. */
    private fun brokenLimits(palette: Palette): List<String> = buildList {
        fun atLeast(limit: Double, actual: Double, what: String) {
            if (actual < limit) add(what)
        }
        val blocks = PieceType.entries.map { it.name to palette.pieces.getValue(it) } + ("junk" to palette.junk)
        for ((name, color) in blocks) {
            atLeast(SHAPE_CONTRAST, contrast(color, palette.wellBackground), "$name on the well")
        }
        atLeast(TEXT_CONTRAST, contrast(palette.text, palette.background), "text on the background")
        atLeast(TEXT_CONTRAST, contrast(palette.text, palette.wellBackground), "text on the well")
        atLeast(TEXT_CONTRAST, contrast(palette.textMuted, palette.background), "textMuted on the background")
        atLeast(TEXT_CONTRAST, contrast(palette.accent, palette.background), "accent on the background")
        atLeast(TEXT_CONTRAST, contrast(palette.button, palette.background), "button on the background")
        atLeast(TEXT_CONTRAST, contrast(palette.buttonText, palette.button), "buttonText on button")
        // A light theme needs more than colors: see ADR 0025, "Themes: later".
        atLeast(TEXT_CONTRAST, contrast(Color.White, palette.background), "white on the background")
        atLeast(TEXT_CONTRAST, contrast(Color.White, palette.wellBackground), "white on the well")
        for ((index, a) in blocks.withIndex()) {
            for (b in blocks.drop(index + 1)) {
                atLeast(APART, distance(a.second, b.second), "${a.first} and ${b.first}")
            }
        }
    }

    /** The WCAG contrast of two colors, whichever is the lighter one. */
    private fun contrast(a: Color, b: Color): Double {
        val lighter = maxOf(a.luminance(), b.luminance())
        val darker = minOf(a.luminance(), b.luminance())
        return (lighter + 0.05) / (darker + 0.05)
    }

    /** How different two colors look: their distance in Oklab. Black and white are 1 apart. */
    private fun distance(a: Color, b: Color): Double {
        val first = a.convert(ColorSpaces.Oklab)
        val second = b.convert(ColorSpaces.Oklab)
        val (l, m, n) = listOf(first.red - second.red, first.green - second.green, first.blue - second.blue)
        return sqrt((l * l + m * m + n * n).toDouble())
    }

    private companion object {
        const val SHAPE_CONTRAST = 3.0
        const val TEXT_CONTRAST = 4.5
        const val APART = 0.15
    }
}
