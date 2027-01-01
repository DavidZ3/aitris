package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.Palette

/** How many next pieces the column beside the board shows. */
internal const val NEXT_COLUMN_PIECES = 5

/** Test tag of the column of next pieces beside the board. */
internal const val NEXT_COLUMN_TAG = "nextColumn"

internal val NEXT_COLUMN_WIDTH = 44.dp

/** The block size of the piece that spawns next, and of the ones after it. */
private val FIRST_CELL = 10.5.dp
private val LATER_CELL = 8.5.dp

/** The height of the first piece's part of the column, which a line divides from the rest. */
private val FIRST_SLOT = 44.dp
private val LATER_SLOT = 32.dp
private val BOTTOM_SPACE = 4.dp

private val NEXT_COLUMN_HEIGHT = FIRST_SLOT + LATER_SLOT * (NEXT_COLUMN_PIECES - 1) + BOTTOM_SPACE

/**
 * [LiveNextColumn]'s picture: the next pieces as one list, soonest on top, the first one larger, in a
 * panel that looks like the well. It is one node to a screen reader. It has a graphics layer of its
 * own, so that the well beside it can draw a falling piece without drawing this again.
 */
@Composable
internal fun NextColumn(next: List<PieceType>, palette: Palette, modifier: Modifier = Modifier) {
    val description = "Next pieces: " + next.joinToString()
    Canvas(
        modifier
            .graphicsLayer()
            .testTag(NEXT_COLUMN_TAG)
            .semantics { contentDescription = description },
    ) {
        val panel = Size(size.width, NEXT_COLUMN_HEIGHT.toPx().coerceAtMost(size.height))
        drawRect(palette.wellBackground, size = panel)
        drawRect(palette.wellBorder, size = panel, style = Stroke(width = 2.dp.toPx()))
        val divider = FIRST_SLOT.toPx()
        drawLine(palette.wellBorder, Offset(0f, divider), Offset(size.width, divider), strokeWidth = 2.dp.toPx())
        nextColumnBlocks(next, size.width, density, palette).forEach {
            drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
        }
    }
}

/** The column with its pieces read here and not in the screen, so that only it follows them. */
@Composable
internal fun LiveNextColumn(next: State<List<PieceType>>, palette: Palette) {
    NextColumn(next.value, palette)
}

/**
 * Every block of a column [width] pixels wide at [density] pixels per dp, in draw order. Each piece
 * is centered in its part of the column, and no more than [NEXT_COLUMN_PIECES] of [next] are drawn.
 */
internal fun nextColumnBlocks(
    next: List<PieceType>,
    width: Float,
    density: Float,
    palette: Palette,
): List<PreviewBlock> = next.take(NEXT_COLUMN_PIECES).flatMapIndexed { index, type ->
    val cell = (if (index == 0) FIRST_CELL else LATER_CELL).value * density
    val centerY = density * if (index == 0) {
        FIRST_SLOT.value / 2
    } else {
        FIRST_SLOT.value + LATER_SLOT.value * (index - 0.5f)
    }
    val square = cell * 4
    val corner = Offset((width - square) / 2, centerY - square / 2)
    val color = palette.pieces.getValue(type)
    previewCellOrigins(type, square).map { PreviewBlock(corner + it, cell, color) }
}
