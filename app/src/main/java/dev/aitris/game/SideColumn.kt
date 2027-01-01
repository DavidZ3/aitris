package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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

/** What the hold box shows: two equal values draw the same box. */
internal data class SideHold(val type: PieceType?, val available: Boolean)

/** The part of this snapshot that the hold box beside the board shows. */
internal fun GameSnapshot.toSideHold() = SideHold(hold, holdAvailable)

/** The part of this snapshot that stands beside the board: the next pieces, soonest first. */
internal fun GameSnapshot.toNextList(): List<PieceType> = next.take(NEXT_COLUMN_PIECES)

/*
 * Each piece is sized by its own width: its blocks are as large as the cap of its place, and smaller
 * only where the piece would be wider than the box (the I, which is four blocks wide). All in dp of
 * the design, in which the column is COLUMN_WIDTH wide.
 */
private const val LARGE_CELL_CAP = 22.5f
private const val SMALL_CELL_CAP = 18f
private const val PIECE_WIDTH = 71f

private const val LABEL_HEIGHT = 16f
private const val HOLD_HEIGHT = 70f
private const val FIRST_SLOT = 76f
private const val LATER_SLOT = 54f
private const val BELOW_FIRST = 3f
private const val BOTTOM_SPACE = 6f
private const val NEXT_HEIGHT = FIRST_SLOT + LATER_SLOT * (NEXT_COLUMN_PIECES - 1) + BOTTOM_SPACE

/** The label "HOLD" and the box with the held piece. To a screen reader it is one node. */
@Composable
internal fun HoldBox(hold: SideHold, palette: Palette, scale: SideScale) {
    val type = hold.type
    val description = when {
        type == null -> "Hold: empty"
        hold.available -> "Hold: $type"
        else -> "Hold: $type, not available"
    }
    Column(
        Modifier
            .graphicsLayer()
            .clearAndSetSemantics {
                testTag = "holdPreview"
                contentDescription = description
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SectionLabel("HOLD", palette, scale)
        Canvas(Modifier.fillMaxWidth().height(scale.dp(HOLD_HEIGHT))) {
            drawBox(palette, size.width / COLUMN_WIDTH)
            holdBlocks(type, hold.available, size.width, palette).forEach {
                drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
            }
        }
    }
}

/**
 * The label "NEXT" and the next pieces as one list, soonest on top, the first one larger and in a
 * bright frame of its own. To a screen reader it is one node. It has a graphics layer of its own, so
 * that the well beside it can draw a falling piece without drawing this again.
 */
@Composable
internal fun NextColumn(
    next: List<PieceType>,
    palette: Palette,
    modifier: Modifier = Modifier,
    scale: SideScale = SideScale(1f),
) {
    val description = "Next pieces: " + next.joinToString()
    Column(
        modifier
            .graphicsLayer()
            .clearAndSetSemantics {
                testTag = NEXT_COLUMN_TAG
                contentDescription = description
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SectionLabel("NEXT", palette, scale)
        Canvas(Modifier.fillMaxWidth().height(scale.dp(NEXT_HEIGHT))) {
            val unit = size.width / COLUMN_WIDTH
            drawBox(palette, unit)
            drawFirstFrame(palette, FIRST_SLOT * unit, unit)
            nextBlocks(next, size.width, palette).forEach {
                drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
            }
        }
    }
}

/** The hold box with its piece read here and not in the screen, so that only it follows it. */
@Composable
internal fun LiveHoldBox(hold: State<SideHold>, palette: Palette, scale: SideScale) {
    HoldBox(hold.value, palette, scale)
}

/** The next pieces read here and not in the screen, so that only they follow them. */
@Composable
internal fun LiveNextColumn(next: State<List<PieceType>>, palette: Palette, scale: SideScale) {
    NextColumn(next.value, palette, scale = scale)
}

@Composable
private fun SectionLabel(text: String, palette: Palette, scale: SideScale) {
    Box(Modifier.height(scale.dp(LABEL_HEIGHT)), contentAlignment = Alignment.TopCenter) {
        Text(
            text,
            color = palette.text.copy(alpha = BRIGHT),
            fontSize = scale.sp(12f),
            lineHeight = scale.sp(14f),
            letterSpacing = scale.sp(1f),
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * The blocks of the held piece in a box [width] pixels wide, dimmed when hold is not [available]. An
 * empty hold has none.
 */
internal fun holdBlocks(hold: PieceType?, available: Boolean, width: Float, palette: Palette): List<PreviewBlock> {
    if (hold == null) return emptyList()
    val color = previewColor(palette.pieces.getValue(hold), dimmed = !available)
    val unit = width / COLUMN_WIDTH
    return pieceBlocks(hold, LARGE_CELL_CAP, Offset(width / 2, HOLD_HEIGHT / 2 * unit), unit, color)
}

/**
 * Every block of the next pieces in a box [width] pixels wide, in draw order. Each piece is centered
 * in its part, and no more than [NEXT_COLUMN_PIECES] of [next] are drawn.
 */
internal fun nextBlocks(next: List<PieceType>, width: Float, palette: Palette): List<PreviewBlock> {
    val unit = width / COLUMN_WIDTH
    return next.take(NEXT_COLUMN_PIECES).flatMapIndexed { index, type ->
        val centerY = unit * if (index == 0) {
            FIRST_SLOT / 2
        } else {
            FIRST_SLOT + BELOW_FIRST + LATER_SLOT * (index - 0.5f)
        }
        val cap = if (index == 0) LARGE_CELL_CAP else SMALL_CELL_CAP
        pieceBlocks(type, cap, Offset(width / 2, centerY), unit, palette.pieces.getValue(type))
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
