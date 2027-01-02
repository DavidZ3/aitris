package dev.aitris.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.aitris.engine.Block
import dev.aitris.engine.PieceType

/**
 * A theme: every color of the app. See APP.md section 5.
 *
 * @property button the fill of a button, and the label of a text button, which lies on [background].
 * @property buttonText the label of a filled button.
 */
data class Palette(
    val background: Color,
    val wellBackground: Color,
    val gridLine: Color,
    val wellBorder: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    val button: Color,
    val buttonText: Color,
    val pieces: Map<PieceType, Color>,
    val junk: Color,
) {
    /** The colour of the landing ghost of each piece (APP.md section 4), worked out once. */
    val ghosts: Map<PieceType, Color> = pieces.mapValues { ghostColor(it.value, wellBackground) }

    /** The header and bottom bands and the panels beside the board, where the pieces stand there. */
    val band: Color = lerp(background, wellBorder, BAND_MIX)

    /** The blocks of the skyline in the bottom band. */
    val skyline: Color = lerp(background, wellBorder, SKYLINE_MIX)

    /** The rows of the well above the line at row 20. */
    val bufferBackground: Color = lerp(wellBackground, background, BUFFER_MIX)

    /** The part of the progress ring that is not filled yet. */
    val ringTrack: Color = lerp(background, wellBorder, TRACK_MIX)

    /** The outline around the first next piece beside the board. */
    val firstOutline: Color = lerp(wellBorder, textMuted, OUTLINE_MIX)

    /** The name of the mode on the top rows of the well: faint, and over whichever ground lies there. */
    val modeName: Color = lerp(wellBorder, button, MODE_NAME_MIX).copy(alpha = MODE_NAME_ALPHA)

    /** The version in the corner of the menu: readable when looked for, and quiet otherwise. */
    val version: Color = lerp(background, textMuted, VERSION_MIX)

    /** The colour of a locked [block]. */
    fun colorOf(block: Block): Color = when (block) {
        is PieceType -> pieces.getValue(block)
        Block.Junk -> junk
    }
}

private const val BAND_MIX = 0.38f
private const val SKYLINE_MIX = 0.63f
private const val BUFFER_MIX = 0.5f
private const val TRACK_MIX = 0.82f
private const val OUTLINE_MIX = 0.7f
private const val MODE_NAME_MIX = 0.05f
private const val MODE_NAME_ALPHA = 0.55f
private const val VERSION_MIX = 0.35f

private const val GHOST_ALPHA = 0.5f
private const val GHOST_ALPHA_STEP = 0.01f
private const val GHOST_MIN_CONTRAST = 3f

/**
 * [piece] at the smallest alpha from [GHOST_ALPHA] up that stands out [GHOST_MIN_CONTRAST] to 1 from
 * [well] when drawn over it, or opaque when none does. For a [well] darker than the piece.
 */
private fun ghostColor(piece: Color, well: Color): Color =
    generateSequence(GHOST_ALPHA) { it + GHOST_ALPHA_STEP }
        .takeWhile { it < 1f }
        .map { piece.copy(alpha = it) }
        .firstOrNull { contrast(it.compositeOver(well), well) >= GHOST_MIN_CONTRAST }
        ?: piece

/** The WCAG contrast of [lighter] against [darker]. */
private fun contrast(lighter: Color, darker: Color): Float =
    (lighter.luminance() + 0.05f) / (darker.luminance() + 0.05f)

/** The default dark palette. */
val DuskPalette = Palette(
    background = Color(0xFF12131F),
    wellBackground = Color(0xFF1A1C2C),
    gridLine = Color(0xFF26293D),
    wellBorder = Color(0xFF3A3F5C),
    text = Color(0xFFE8E6F0),
    textMuted = Color(0xFF9A98AC),
    accent = Color(0xFFF2B880),
    button = Color(0xFFD0BCFF),
    buttonText = Color(0xFF381E72),
    pieces = mapOf(
        PieceType.I to Color(0xFF00F0F0),
        PieceType.O to Color(0xFFF0F000),
        PieceType.T to Color(0xFFA000F0),
        PieceType.S to Color(0xFF00F000),
        PieceType.Z to Color(0xFFF00000),
        PieceType.J to Color(0xFF2060FF),
        PieceType.L to Color(0xFFF0A000),
    ),
    junk = Color(0xFF8E8E98),
)
