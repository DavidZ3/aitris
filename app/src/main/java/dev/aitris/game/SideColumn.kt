package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.Palette
import kotlin.math.min

/** How many next pieces the column beside the board shows. */
internal const val NEXT_COLUMN_PIECES = 5

/** Test tag of the next pieces beside the board, with their label. */
internal const val NEXT_COLUMN_TAG = "nextColumn"

/** What the hold panel shows: two equal values draw the same panel. */
internal data class SideHold(val type: PieceType?, val available: Boolean)

/** The part of this snapshot that the hold panel beside the board shows. */
internal fun GameSnapshot.toSideHold() = SideHold(hold, holdAvailable)

/** The part of this snapshot that stands beside the board: the next pieces, soonest first. */
internal fun GameSnapshot.toNextList(): List<PieceType> = next.take(NEXT_COLUMN_PIECES)

/*
 * Each piece is sized by its own width: its blocks are as large as the cap of its place, and smaller
 * only where the piece would be wider than the panel (the I, which is four blocks wide). All in dp of
 * the design, in which the column is COLUMN_WIDTH wide.
 */
private const val LARGE_CELL_CAP = 17.5f
private const val SMALL_CELL_CAP = 14.5f
private const val PIECE_WIDTH = 54f

/** The top of both panels, which holds the label. */
private const val LABEL_HEIGHT = 26f
internal const val HOLD_HEIGHT = 90f
private const val FIRST_SLOT = 80f
private const val LATER_SLOT = 62f
private const val BELOW_FIRST = 2f
private const val BOTTOM_SPACE = 4f
internal const val NEXT_HEIGHT =
    LABEL_HEIGHT + FIRST_SLOT + BELOW_FIRST + LATER_SLOT * (NEXT_COLUMN_PIECES - 1) + BOTTOM_SPACE

/** The middle of the held piece, from the top of its panel. */
private const val HELD_CENTER = (HOLD_HEIGHT + LABEL_HEIGHT - 6f) / 2

private const val CORNER = 4f
private const val OUTLINE = 1.5f
private const val LABEL_TOP = 6f

/** How bright the labels are against the text color. */
private const val LABEL_ALPHA = 0.85f

/** The panel "HOLD" with the held piece. To a screen reader it is one node. [onDraw] tells a test of each draw. */
@Composable
internal fun HoldPanel(hold: SideHold, palette: Palette, scale: SideScale, onDraw: () -> Unit = {}) {
    val type = hold.type
    val description = when {
        type == null -> "Hold: empty"
        hold.available -> "Hold: $type"
        else -> "Hold: $type, not available"
    }
    Panel(
        "HOLD",
        palette,
        scale,
        Modifier
            .height(scale.dp(HOLD_HEIGHT))
            .clearAndSetSemantics {
                testTag = "holdPreview"
                contentDescription = description
            },
    ) {
        onDraw()
        holdBlocks(type, hold.available, size.width, palette).forEach {
            drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
        }
    }
}

/**
 * The panel "NEXT" with the next pieces as one list, soonest on top, the first one larger and
 * outlined. To a screen reader it is one node. It has a graphics layer of its own, so that the well
 * beside it can draw a falling piece without drawing this again.
 */
@Composable
internal fun NextColumn(
    next: List<PieceType>,
    palette: Palette,
    modifier: Modifier = Modifier,
    scale: SideScale = SideScale(1f),
) {
    val description = "Next pieces: " + next.joinToString()
    Panel(
        "NEXT",
        palette,
        scale,
        modifier
            .height(scale.dp(NEXT_HEIGHT))
            .clearAndSetSemantics {
                testTag = NEXT_COLUMN_TAG
                contentDescription = description
            },
    ) {
        drawFirstOutline(palette, size.width / COLUMN_WIDTH)
        nextBlocks(next, size.width, palette).forEach {
            drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
        }
    }
}

/** The hold panel with its piece read here and not in the screen, so that only it follows it. */
@Composable
internal fun LiveHoldPanel(hold: State<SideHold>, palette: Palette, scale: SideScale) {
    HoldPanel(hold.value, palette, scale)
}

/** The next pieces read here and not in the screen, so that only they follow them. */
@Composable
internal fun LiveNextColumn(next: State<List<PieceType>>, palette: Palette, scale: SideScale) {
    NextColumn(next.value, palette, scale = scale)
}

/** A plain panel of the column, the pixels of one dp of the design being [unit]. */
internal fun DrawScope.drawPanel(palette: Palette, unit: Float) {
    drawRoundRect(palette.band, cornerRadius = CornerRadius(CORNER * unit))
}

private fun DrawScope.drawFirstOutline(palette: Palette, unit: Float) {
    val stroke = OUTLINE * unit
    drawRoundRect(
        color = palette.firstOutline,
        topLeft = Offset(stroke / 2, LABEL_HEIGHT * unit),
        size = Size(size.width - stroke, FIRST_SLOT * unit),
        cornerRadius = CornerRadius(CORNER * unit),
        style = Stroke(stroke),
    )
}

/** A panel with its [label] at the top, and [content] drawn over its whole area. */
@Composable
private fun Panel(
    label: String,
    palette: Palette,
    scale: SideScale,
    modifier: Modifier,
    content: DrawScope.() -> Unit,
) {
    Box(modifier.fillMaxWidth().graphicsLayer(), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.fillMaxSize()) {
            drawPanel(palette, size.width / COLUMN_WIDTH)
            content()
        }
        Box(Modifier.height(scale.dp(LABEL_HEIGHT)), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = palette.text.copy(alpha = LABEL_ALPHA),
                fontSize = scale.sp(12f),
                lineHeight = scale.sp(LABEL_HEIGHT - LABEL_TOP),
                letterSpacing = scale.sp(1f),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * The blocks of the held piece in a panel [width] pixels wide, dimmed when hold is not [available].
 * An empty hold has none.
 */
internal fun holdBlocks(hold: PieceType?, available: Boolean, width: Float, palette: Palette): List<PreviewBlock> {
    if (hold == null) return emptyList()
    val color = previewColor(palette.pieces.getValue(hold), dimmed = !available)
    val unit = width / COLUMN_WIDTH
    return pieceBlocks(hold, LARGE_CELL_CAP, Offset(width / 2, HELD_CENTER * unit), unit, color)
}

/**
 * Every block of the next pieces in a panel [width] pixels wide, in draw order. Each piece is
 * centered in its part, and no more than [NEXT_COLUMN_PIECES] of [next] are drawn.
 */
internal fun nextBlocks(next: List<PieceType>, width: Float, palette: Palette): List<PreviewBlock> {
    val unit = width / COLUMN_WIDTH
    return next.take(NEXT_COLUMN_PIECES).flatMapIndexed { index, type ->
        val below = if (index == 0) FIRST_SLOT / 2 else FIRST_SLOT + BELOW_FIRST + LATER_SLOT * (index - 0.5f)
        val cap = if (index == 0) LARGE_CELL_CAP else SMALL_CELL_CAP
        val center = Offset(width / 2, (LABEL_HEIGHT + below) * unit)
        pieceBlocks(type, cap, center, unit, palette.pieces.getValue(type))
    }
}

/** The blocks of [type] in spawn rotation around [center], at most [cap] dp of the design each. */
private fun pieceBlocks(type: PieceType, cap: Float, center: Offset, unit: Float, color: Color): List<PreviewBlock> {
    val columns = type.cells(Rotation.SPAWN).map { it.x }.distinct().size
    val cell = min(cap, PIECE_WIDTH / columns) * unit
    val square = cell * 4
    val corner = Offset(center.x - square / 2, center.y - square / 2)
    return previewCellOrigins(type, square).map { PreviewBlock(corner + it, cell, color) }
}
