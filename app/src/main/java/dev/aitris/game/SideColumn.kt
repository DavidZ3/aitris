package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.Palette
import kotlin.math.min

/** How many next pieces the column beside the board shows. */
internal const val NEXT_COLUMN_PIECES = 5

/** Test tag of the whole column beside the board. */
internal const val SIDE_COLUMN_TAG = "sideColumn"

/** Test tag of the next pieces in that column, with their label. */
internal const val NEXT_COLUMN_TAG = "nextColumn"

internal val SIDE_COLUMN_WIDTH = 62.dp

/** What the column beside the board shows: two equal values draw the same column. */
internal data class SidePieces(val hold: PieceType?, val holdAvailable: Boolean, val next: List<PieceType>)

/** The part of this snapshot that the column beside the board shows. */
internal fun GameSnapshot.toSidePieces() = SidePieces(hold, holdAvailable, next.take(NEXT_COLUMN_PIECES))

/*
 * Each piece is sized by its own width: its blocks are as large as the cap of its place, and smaller
 * only where the piece would be wider than its place allows (the I, which is four blocks wide). The
 * held piece and the piece that spawns next have the larger cap.
 */
private val LARGE_CELL_CAP = 18.dp
private val SMALL_CELL_CAP = 15.dp
private val LARGE_PIECE_WIDTH = 56.dp
private val SMALL_PIECE_WIDTH = 52.dp

private val HOLD_HEIGHT = 52.dp
private val SECTION_GAP = 16.dp

/** The height of the first next piece's part, which has a lighter frame of its own. */
private val FIRST_SLOT = 56.dp
private val LATER_SLOT = 44.dp
private val BOTTOM_SPACE = 4.dp

private val NEXT_HEIGHT = FIRST_SLOT + LATER_SLOT * (NEXT_COLUMN_PIECES - 1) + BOTTOM_SPACE

private val PANEL_BORDER = 1.dp
private val FIRST_BORDER = 1.5.dp

/**
 * The column beside the board: the held piece under "HOLD", a gap, and under "NEXT" the next pieces
 * as one list, soonest on top, the first one larger. The two panels have the well's colors, and only
 * the first next piece has a lighter frame. To a screen reader each of the two is one node. The
 * column has a graphics layer of its own, so that the well beside it can draw a falling piece without
 * drawing this again. Like the top bar it is drawn at a font scale of at most 1.
 */
@Composable
internal fun SideColumn(pieces: SidePieces, palette: Palette, modifier: Modifier = Modifier) {
    WithoutLargerFonts {
        Column(
            modifier
                .width(SIDE_COLUMN_WIDTH)
                .graphicsLayer()
                .testTag(SIDE_COLUMN_TAG),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HoldPanel(pieces.hold, pieces.holdAvailable, palette)
            Spacer(Modifier.height(SECTION_GAP))
            NextPanel(pieces.next, palette)
        }
    }
}

/** The column with its pieces read here and not in the screen, so that only it follows them. */
@Composable
internal fun LiveSideColumn(pieces: State<SidePieces>, palette: Palette) {
    SideColumn(pieces.value, palette)
}

@Composable
private fun HoldPanel(hold: PieceType?, available: Boolean, palette: Palette) {
    val description = when {
        hold == null -> "Hold: empty"
        available -> "Hold: $hold"
        else -> "Hold: $hold, not available"
    }
    Column(
        Modifier.clearAndSetSemantics {
            testTag = "holdPreview"
            contentDescription = description
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PanelLabel("HOLD", palette)
        Canvas(Modifier.fillMaxWidth().height(HOLD_HEIGHT)) {
            drawPanel(palette)
            holdBlocks(hold, available, size.width, density, palette).forEach {
                drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
            }
        }
    }
}

@Composable
private fun NextPanel(next: List<PieceType>, palette: Palette) {
    val description = "Next pieces: " + next.joinToString()
    Column(
        Modifier.clearAndSetSemantics {
            testTag = NEXT_COLUMN_TAG
            contentDescription = description
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PanelLabel("NEXT", palette)
        Canvas(Modifier.fillMaxWidth().height(NEXT_HEIGHT)) {
            drawPanel(palette)
            drawFrame(palette.textMuted, Size(size.width, FIRST_SLOT.toPx()), FIRST_BORDER)
            nextBlocks(next, size.width, density, palette).forEach {
                drawBlock(it.origin.x, it.origin.y, it.cellSize, it.color)
            }
        }
    }
}

@Composable
private fun PanelLabel(text: String, palette: Palette) {
    Text(text, color = palette.textMuted, fontSize = 12.sp, lineHeight = 16.sp)
}

private fun DrawScope.drawPanel(palette: Palette) {
    drawRect(palette.wellBackground)
    drawFrame(palette.wellBorder, size, PANEL_BORDER)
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

/**
 * The blocks of the held piece in a panel [width] pixels wide at [density] pixels per dp, dimmed when
 * hold is not [available]. An empty hold has none.
 */
internal fun holdBlocks(
    hold: PieceType?,
    available: Boolean,
    width: Float,
    density: Float,
    palette: Palette,
): List<PreviewBlock> {
    if (hold == null) return emptyList()
    val color = previewColor(palette.pieces.getValue(hold), dimmed = !available)
    return pieceBlocks(hold, large = true, Offset(width / 2, HOLD_HEIGHT.value / 2 * density), density, color)
}

/**
 * Every block of the next pieces in a panel [width] pixels wide at [density] pixels per dp, in draw
 * order. Each piece is centered in its part, and no more than [NEXT_COLUMN_PIECES] of [next] are drawn.
 */
internal fun nextBlocks(
    next: List<PieceType>,
    width: Float,
    density: Float,
    palette: Palette,
): List<PreviewBlock> = next.take(NEXT_COLUMN_PIECES).flatMapIndexed { index, type ->
    val centerY = density * if (index == 0) {
        FIRST_SLOT.value / 2
    } else {
        FIRST_SLOT.value + LATER_SLOT.value * (index - 0.5f)
    }
    pieceBlocks(type, large = index == 0, Offset(width / 2, centerY), density, palette.pieces.getValue(type))
}

/** The blocks of [type] in spawn rotation around [center], in the size of a [large] place or a small one. */
private fun pieceBlocks(type: PieceType, large: Boolean, center: Offset, density: Float, color: Color): List<PreviewBlock> {
    val columns = type.cells(Rotation.SPAWN).map { it.x }.distinct().size
    val cap = if (large) LARGE_CELL_CAP else SMALL_CELL_CAP
    val width = if (large) LARGE_PIECE_WIDTH else SMALL_PIECE_WIDTH
    val cell = min(cap.value, width.value / columns) * density
    val square = cell * 4
    val corner = Offset(center.x - square / 2, center.y - square / 2)
    return previewCellOrigins(type, square).map { PreviewBlock(corner + it, cell, color) }
}
