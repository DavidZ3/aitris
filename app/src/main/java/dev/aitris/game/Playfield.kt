package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Board
import dev.aitris.engine.GameSnapshot
import dev.aitris.ui.theme.Palette

/**
 * The well: the bottom [rows] rows of the board, drawn in one [Canvas]. Rows above [Board.VISIBLE_HEIGHT]
 * (the side layout shows two) lie on a darker ground over a line.
 * The draw lambda reads only the [WellState] of the snapshot, and the flash and its age, so a new
 * snapshot that looks the same draws nothing, and nothing here recomposes. See APP.md section 4.
 */
@Composable
fun Playfield(
    snapshot: () -> GameSnapshot,
    palette: Palette,
    modifier: Modifier = Modifier,
    showGhost: Boolean = true,
    rows: Int = Board.VISIBLE_HEIGHT,
    flash: () -> LineFlash?,
    flashAgeMs: () -> Float,
) {
    val latestSnapshot by rememberUpdatedState(snapshot)
    // Invalidates the drawing only when the result differs, not with every new snapshot.
    val well by remember { derivedStateOf { latestSnapshot().toWellState() } }
    Canvas(modifier.testTag("playfield")) {
        val cell = size.width / Board.WIDTH
        drawRect(palette.wellBackground)
        val above = (rows - Board.VISIBLE_HEIGHT) * cell
        if (above > 0f) drawRect(palette.bufferBackground, size = Size(size.width, above))
        drawGrid(cell, palette, rows)
        if (above > 0f) drawLine(palette.wellBorder, Offset(0f, above), Offset(size.width, above), 2.dp.toPx())
        visibleCells(well, cell, palette, showGhost, rows).forEach {
            if (it.ghost) {
                drawGhost(it.origin.x, it.origin.y, cell, it.color)
            } else {
                drawBlock(it.origin.x, it.origin.y, cell, it.color)
            }
        }
        drawRect(
            color = palette.wellBorder,
            style = Stroke(width = 2.dp.toPx()),
        )
        val current = flash()
        val age = flashAgeMs()
        flashRows(current, age, cell, rows).forEach {
            drawRect(
                color = Color.White,
                topLeft = Offset(0f, it.top),
                size = Size(size.width, it.height),
                alpha = it.alpha,
            )
        }
        val borderAlpha = quadBorderAlpha(current, age)
        if (borderAlpha > 0f) {
            drawRect(
                color = palette.accent,
                style = Stroke(width = 4.dp.toPx()),
                alpha = borderAlpha,
            )
        }
    }
}

/** What the well draws of a [GameSnapshot]: two equal states give the same picture. */
internal data class WellState(val board: Board, val active: ActivePiece?, val ghost: ActivePiece?)

/** The part of this snapshot that the well draws. */
internal fun GameSnapshot.toWellState() = WellState(board, active, ghost)

/**
 * One block to draw: its top-left screen position and its color. [ghost] is true for a landing
 * ghost cell, which is drawn as an outline instead of a filled block.
 */
internal data class CellDraw(val origin: Offset, val color: Color, val ghost: Boolean = false)

/**
 * Every block that belongs in the well for [well], in draw order: locked cells first (row by
 * row from the floor, left to right), then the ghost (when [showGhost]), then the active piece.
 * Cells at `y >= rows` are hidden and skipped.
 */
internal fun visibleCells(
    well: WellState,
    cell: Float,
    palette: Palette,
    showGhost: Boolean,
    rows: Int = Board.VISIBLE_HEIGHT,
): List<CellDraw> {
    val draws = mutableListOf<CellDraw>()
    for (y in 0 until rows) {
        for (x in 0 until Board.WIDTH) {
            val block = well.board[x, y] ?: continue
            draws += CellDraw(cellOrigin(x, y, cell, rows), palette.colorOf(block))
        }
    }
    draws += ghostCells(well, showGhost, cell, palette, rows)
    well.active?.let { piece ->
        val color = palette.pieces.getValue(piece.type)
        piece.cells()
            .filter { it.y < rows }
            .forEach { draws += CellDraw(cellOrigin(it.x, it.y, cell, rows), color) }
    }
    return draws
}

/**
 * The landing ghost cells for [well], in the ghost color of the active piece. Empty when
 * [showGhost] is false, when there is no active piece or ghost, or when a ghost cell is
 * occupied by the active piece (a resting piece hides its own ghost). Cells at
 * `y >= rows` are skipped.
 */
internal fun ghostCells(
    well: WellState,
    showGhost: Boolean,
    cell: Float,
    palette: Palette,
    rows: Int = Board.VISIBLE_HEIGHT,
): List<CellDraw> {
    val active = well.active ?: return emptyList()
    val ghost = well.ghost ?: return emptyList()
    if (!showGhost) return emptyList()
    val color = palette.ghosts.getValue(active.type)
    val activeCells = active.cells().toSet()
    return ghost.cells()
        .filter { it.y < rows && it !in activeCells }
        .map { CellDraw(cellOrigin(it.x, it.y, cell, rows), color, ghost = true) }
}

/** Screen position of the top-left corner of board cell `(x, y)`. Row 0 is at the floor. */
internal fun cellOrigin(x: Int, y: Int, cellSize: Float, rows: Int = Board.VISIBLE_HEIGHT): Offset =
    Offset(x * cellSize, (rows - 1 - y) * cellSize)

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
