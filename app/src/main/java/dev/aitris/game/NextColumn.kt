package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.Palette
import kotlin.math.min

/** How many next pieces the column beside the board shows. */
internal const val NEXT_COLUMN_PIECES = 5

/** The part of this snapshot that stands beside the board: the next pieces, soonest first. */
internal fun GameSnapshot.toNextList(): List<PieceType> = next.take(NEXT_COLUMN_PIECES)

/** Test tag of the column of next pieces beside the board. */
internal const val NEXT_COLUMN_TAG = "nextColumn"

internal val NEXT_COLUMN_WIDTH = 48.dp

/*
 * Each piece is sized by its own width: its blocks are as large as the cap of its place, and smaller
 * only where the piece would be wider than its place allows (the I, which is four blocks wide). The
 * piece that spawns next has the larger cap.
 */
private val FIRST_CELL_CAP = 14.dp
private val LATER_CELL_CAP = 12.dp
private val FIRST_PIECE_WIDTH = 42.dp
private val LATER_PIECE_WIDTH = 40.dp

/** The height of the first piece's part of the column, which has a lighter frame of its own. */
private val FIRST_SLOT = 56.dp
private val LATER_SLOT = 42.dp
private val BOTTOM_SPACE = 4.dp

private val NEXT_COLUMN_HEIGHT = FIRST_SLOT + LATER_SLOT * (NEXT_COLUMN_PIECES - 1) + BOTTOM_SPACE

private val PANEL_BORDER = 1.dp
private val FIRST_BORDER = 1.5.dp

/**
 * [LiveNextColumn]'s picture: the next pieces as one list, soonest on top, the first one larger, in a
 * panel of the well's colors. It is one node to a screen reader. It has a graphics layer of its own,
 * so that the well beside it can draw a falling piece without drawing this again.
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
        drawFrame(palette.wellBorder, panel, PANEL_BORDER)
        drawFrame(palette.textMuted, Size(size.width, FIRST_SLOT.toPx()), FIRST_BORDER)
        nextColumnBlocks(next, size.width, density, palette).forEach {
            drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
        }
    }
}

/** A frame of [width] that lies wholly inside an area of [area] at the top left corner. */
private fun DrawScope.drawFrame(color: Color, area: Size, width: Dp) {
    val stroke = width.toPx()
    drawRect(
        color = color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(area.width - stroke, area.height - stroke),
        style = Stroke(stroke),
    )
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
    val cell = nextColumnCell(type, first = index == 0).value * density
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

/** The block size of [type] in the column, as the [first] piece or a later one. */
private fun nextColumnCell(type: PieceType, first: Boolean): Dp {
    val columns = type.cells(Rotation.SPAWN).map { it.x }.distinct().size
    val cap = if (first) FIRST_CELL_CAP else LATER_CELL_CAP
    val width = if (first) FIRST_PIECE_WIDTH else LATER_PIECE_WIDTH
    return min(cap.value, width.value / columns).dp
}
