package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.aitris.ui.theme.Palette

/** Further than any inset reaches: the bands run on under the cutout and to the edges of the screen. */
private const val BLEED = 200f

/**
 * The header band and the low band under the board, each closed by a line. Nothing in it changes with
 * the game: it is drawn once for a screen.
 */
@Composable
internal fun SideBackground(fit: SideFit, palette: Palette) {
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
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
    }
}
