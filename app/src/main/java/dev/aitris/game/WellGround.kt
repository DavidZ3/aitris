package dev.aitris.game

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aitris.engine.Board
import dev.aitris.engine.GameMode
import dev.aitris.ui.theme.Palette

/** The text size of the mode's name and the space between its letters, in cells and in text sizes. */
internal const val MODE_NAME_SIZE = 0.84f
private const val MODE_NAME_SPACING = 0.23f

/** The rows at the top of the well over whose middle the name stands. */
private const val MODE_NAME_ROWS = 2

/**
 * Everything of the well that no piece changes: the ground of its [rows] rows, the grid, the line under
 * the rows above [Board.VISIBLE_HEIGHT] and the name of [mode] on the top two rows. It has a graphics
 * layer of its own and reads no game state, so the blocks over it are drawn without it being drawn again.
 * The name is laid out once for each size and mode. It has no semantics: the screen names the mode
 * (APP.md section 6). [onLayout] and [onDraw] tell a test of each layout of the name and each draw.
 */
@Composable
internal fun WellGround(
    mode: GameMode?,
    palette: Palette,
    rows: Int,
    modifier: Modifier = Modifier,
    onLayout: () -> Unit = {},
    onDraw: () -> Unit = {},
) {
    val measurer = rememberTextMeasurer()
    // The typeface the name is set in: the capital height is taken from it.
    val typeface = LocalFontFamilyResolver.current.resolve(fontWeight = FontWeight.Bold)
    Spacer(
        modifier
            .graphicsLayer()
            .drawWithCache {
                val cell = size.width / Board.WIDTH
                val name = mode?.let {
                    onLayout()
                    measurer.modeName(it, cell, this)
                }
                // The capitals stand in the middle of the two rows; the baseline is half their height below it.
                val baseline = cell * MODE_NAME_ROWS / 2 + capitalHeight(typeface.value as Typeface, cell * MODE_NAME_SIZE) / 2
                onDrawBehind {
                    onDraw()
                    drawGround(cell, palette, rows)
                    if (name != null) {
                        val left = (size.width - name.size.width) / 2
                        drawText(name, palette.modeName, Offset(left, baseline - name.firstBaseline))
                    }
                }
            },
    )
}

/** The name of [mode] at the size the cell asks for, whatever the system's font size is. */
private fun TextMeasurer.modeName(mode: GameMode, cell: Float, density: Density): TextLayoutResult {
    val unscaled = Density(density.density, 1f)
    val size = cell * MODE_NAME_SIZE / unscaled.density
    return measure(
        mode.name,
        TextStyle(fontSize = size.sp, fontWeight = FontWeight.Bold, letterSpacing = (size * MODE_NAME_SPACING).sp),
        softWrap = false,
        maxLines = 1,
        density = unscaled,
    )
}

private fun capitalHeight(typeface: Typeface, textSize: Float): Float {
    val paint = Paint()
    paint.textSize = textSize
    paint.typeface = typeface
    val bounds = Rect()
    paint.getTextBounds("E", 0, 1, bounds)
    return -bounds.top.toFloat()
}

private fun DrawScope.drawGround(cell: Float, palette: Palette, rows: Int) {
    drawRect(palette.wellBackground)
    val above = (rows - Board.VISIBLE_HEIGHT) * cell
    if (above > 0f) drawRect(palette.bufferBackground, size = Size(size.width, above))
    drawGrid(cell, palette, rows)
    if (above > 0f) drawLine(palette.wellBorder, Offset(0f, above), Offset(size.width, above), 2.dp.toPx())
}

private fun DrawScope.drawGrid(cell: Float, palette: Palette, rows: Int) {
    for (i in 1 until Board.WIDTH) {
        drawLine(
            color = palette.gridLine,
            start = Offset(i * cell, 0f),
            end = Offset(i * cell, size.height),
            strokeWidth = 1f,
        )
    }
    for (j in 1 until rows) {
        drawLine(
            color = palette.gridLine,
            start = Offset(0f, j * cell),
            end = Offset(size.width, j * cell),
            strokeWidth = 1f,
        )
    }
}
