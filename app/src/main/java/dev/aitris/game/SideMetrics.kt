package dev.aitris.game

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aitris.engine.Board
import kotlin.math.max
import kotlin.math.min

/*
 * The layout with the pieces beside the board is designed for a screen 384 dp wide. These are its
 * places and spacings in dp there; on another screen all of them are scaled by one factor (APP.md
 * section 6).
 */
internal const val DESIGN_WIDTH = 384f

/** The header band ends this far from the top of the screen, or lower where the cutout needs it. */
private const val HEADER_END = 104f

/** The room the header's numbers need, above the end of its band. */
internal const val HEADER_CONTENT = 56f

/** The header's place for the pause button, and how far it stays from the side of the screen. */
internal const val PAUSE_CELL_WIDTH = 68f
internal const val PAUSE_EDGE = 3f

/** How far the gesture area stays from the sides of the screen, as with the top bar. At the bottom it is [BELOW_BOARD]. */
internal const val AREA_PADDING = 8f

internal const val BOARD_EDGE = 9f
internal const val BOARD_WIDTH = 300f
internal const val BOARD_CELL = BOARD_WIDTH / Board.WIDTH
internal const val BOARD_BELOW_HEADER = 8f
internal const val COLUMN_EDGE = 7f
internal const val COLUMN_WIDTH = 60f

/** The bottom band starts this far below the board, and the screen needs at least this much there. */
internal const val BELOW_BOARD = 4f

/** With room for them the board also shows the two rows above the visible ones, where pieces come in. */
internal const val TALL_ROWS = Board.VISIBLE_HEIGHT + 2

/** Turns the measures above into those of this screen. */
internal class SideScale(private val factor: Float) {
    fun dp(design: Float): Dp = (design * factor).dp

    fun sp(design: Float): TextUnit = (design * factor).sp
}

/**
 * How the design lies on one screen: its [scale], the [rows] the board shows, and [headerBottom], the
 * end of the header band in dp below the top inset.
 */
internal data class SideFit(val scale: Float, val rows: Int, val headerBottom: Float)

/**
 * The fit on a screen [width] dp wide with [height] dp between the insets, under a top inset of
 * [topInset] dp. The board is as wide as the screen's width allows. It shows [TALL_ROWS] rows when
 * they fit under the header at that width, else the visible ones, and only when those do not fit
 * either is everything made smaller.
 */
internal fun sideFit(width: Float, height: Float, topInset: Float): SideFit {
    val screen = topInset + height
    fun headerEnd(scale: Float) = max(HEADER_END * scale, topInset + HEADER_CONTENT * scale)
    fun below(rows: Int) = BOARD_BELOW_HEADER + rows * BOARD_CELL + BELOW_BOARD
    fun fits(scale: Float, rows: Int) = headerEnd(scale) + below(rows) * scale <= screen

    var scale = width / DESIGN_WIDTH
    val rows = if (fits(scale, TALL_ROWS)) TALL_ROWS else Board.VISIBLE_HEIGHT
    if (!fits(scale, rows)) {
        scale = min(screen / (HEADER_END + below(rows)), height / (HEADER_CONTENT + below(rows)))
    }
    return SideFit(scale, rows, headerEnd(scale) - topInset)
}
