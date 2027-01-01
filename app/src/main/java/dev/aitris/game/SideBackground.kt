package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.aitris.ui.theme.Palette

/** Further than any inset reaches: the bands run on under the cutout and to the edges of the screen. */
private const val BLEED = 200f

/** The skyline at the bottom: how many blocks high it is in each of its columns, across the screen. */
private val SKYLINE = listOf(2, 2, 2, 2, 1, 1, 1, 0, 0, 1, 1, 2, 1, 2, 2, 2)
private const val SKYLINE_GAP = 1f
private const val SKYLINE_CORNER = 4f

/**
 * The header band and the low band under the board, each closed by a line, with a faint skyline of
 * blocks at the bottom. Nothing in it changes with
 * the game: it is drawn once for a screen, and [onDraw] tells a test of each draw.
 */
@Composable
internal fun SideBackground(fit: SideFit, palette: Palette, onDraw: () -> Unit = {}) {
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        onDraw()
        val bleed = BLEED.dp.toPx()
        val header = fit.headerBottom.dp.toPx()
        val board = BOARD_BELOW_HEADER + fit.rows * BOARD_CELL + BELOW_BOARD
        val bottom = header + (board * fit.scale).dp.toPx()
        val wide = size.width + 2 * bleed
        drawRect(palette.band, Offset(-bleed, -bleed), Size(wide, header + bleed))
        drawRect(palette.band, Offset(-bleed, bottom), Size(wide, size.height - bottom + bleed))
        for (y in listOf(header, bottom)) {
            drawLine(palette.wellBorder, Offset(-bleed, y), Offset(size.width + bleed, y), 1.dp.toPx())
        }
        drawSkyline(bottom, palette)
    }
}

/** The skyline, standing on the bottom edge, as many of its rows as fit under the line at [band]. */
private fun DrawScope.drawSkyline(band: Float, palette: Palette) {
    val block = size.width / SKYLINE.size
    val gap = SKYLINE_GAP.dp.toPx()
    val rows = ((size.height - band) / block).toInt()
    val corner = CornerRadius(SKYLINE_CORNER.dp.toPx())
    SKYLINE.forEachIndexed { column, height ->
        for (row in 0 until minOf(height, rows)) {
            val topLeft = Offset(column * block + gap, size.height - (row + 1) * block + gap)
            drawRoundRect(palette.skyline, topLeft, Size(block - 2 * gap, block - 2 * gap), corner)
        }
    }
}
