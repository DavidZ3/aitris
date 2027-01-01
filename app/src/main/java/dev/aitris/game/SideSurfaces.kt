package dev.aitris.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.aitris.ui.theme.Palette

/* What is painted behind and around the pieces beside the board. [unit] is the pixels of one dp of the design. */

private const val BOX_RADIUS = 5f
private const val BOX_BORDER = 1f
private const val FIRST_BORDER = 1.5f

/** How bright the labels and the first next piece's frame are against the text color. */
internal const val BRIGHT = 0.85f

/** The box of hold or next, in the colors of the well, filling the area. */
internal fun DrawScope.drawBox(palette: Palette, unit: Float) {
    drawRoundRect(palette.wellBackground, cornerRadius = CornerRadius(BOX_RADIUS * unit))
    drawFrame(palette.wellBorder, size, BOX_BORDER * unit, BOX_RADIUS * unit)
}

/** The bright frame around the first next piece, [height] pixels from the top of the area. */
internal fun DrawScope.drawFirstFrame(palette: Palette, height: Float, unit: Float) {
    drawFrame(palette.text.copy(alpha = BRIGHT), Size(size.width, height), FIRST_BORDER * unit, BOX_RADIUS * unit)
}

/** A frame of [stroke] pixels that lies wholly inside an area of [area] at the top left corner. */
private fun DrawScope.drawFrame(color: Color, area: Size, stroke: Float, radius: Float) {
    drawRoundRect(
        color = color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(area.width - stroke, area.height - stroke),
        cornerRadius = CornerRadius(radius),
        style = Stroke(stroke),
    )
}
