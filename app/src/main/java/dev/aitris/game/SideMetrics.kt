package dev.aitris.game

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The layout with the pieces beside the board is designed for a screen 384 dp wide. These are its
 * places and outer spacings in dp there; on another screen all of them are scaled by one factor
 * (APP.md section 6).
 */
internal const val DESIGN_WIDTH = 384f

/** The room above the header, under the cutout. */
internal const val TOP_SPACE = 8f
internal const val HEADER_HEIGHT = 72f

/** How far the header stays from the sides of the screen. */
internal const val HEADER_EDGE = 3f

/** The header's place for the pause button, over the column. */
internal const val PAUSE_CELL_WIDTH = 87f

/** How far the gesture area stays from the sides and the bottom of the screen, as with the top bar. */
internal const val AREA_PADDING = 8f

internal const val BOARD_EDGE = 9f
internal const val BOARD_WIDTH = 282f
internal const val BOARD_BELOW_HEADER = 9f
internal const val COLUMN_EDGE = 8f
internal const val COLUMN_WIDTH = 79f
internal const val COLUMN_BELOW_HEADER = 8f
private const val BOTTOM_SPACE = 12f

internal const val DESIGN_HEIGHT =
    TOP_SPACE + HEADER_HEIGHT + BOARD_BELOW_HEADER + 2 * BOARD_WIDTH + BOTTOM_SPACE

/** Turns the measures above into those of this screen. */
internal class SideScale(private val factor: Float) {
    fun dp(design: Float): Dp = (design * factor).dp

    fun sp(design: Float): TextUnit = (design * factor).sp
}
