package dev.aitris.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.Palette

private const val SECTION_GAP = 15f
private const val NUMBERS_HEIGHT = 136f

/**
 * The game screen with the pieces beside the board: a header over the well and the column of hold,
 * next and two smaller numbers, left of the well when [columnOnTheLeft]. It is the design of APP.md
 * section 6 scaled to fit, its top under the cutout. Everything under the header is the gesture area,
 * down to the bottom of the screen; [gestures] goes on it. [well] is put in the well's place.
 */
@Composable
internal fun SideLayout(
    columnOnTheLeft: Boolean,
    palette: Palette,
    score: State<SideScore>,
    hold: State<SideHold>,
    next: State<List<PieceType>>,
    elapsedMs: () -> Long,
    onPause: () -> Unit,
    gestures: Modifier,
    well: @Composable BoxScope.() -> Unit,
) {
    WithoutLargerFonts {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(palette.background)
                .safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val scale = SideScale(minOf(maxWidth.value / DESIGN_WIDTH, maxHeight.value / DESIGN_HEIGHT))
            Column(Modifier.width(scale.dp(DESIGN_WIDTH)).fillMaxHeight()) {
                Spacer(Modifier.height(scale.dp(TOP_SPACE)))
                SideHeader(
                    score = score,
                    pauseOnTheLeft = columnOnTheLeft,
                    palette = palette,
                    scale = scale,
                    elapsedMs = elapsedMs,
                    onPause = onPause,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(scale.dp(HEADER_HEIGHT))
                        .padding(horizontal = scale.dp(HEADER_EDGE))
                        .testTag("topBar"),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(
                            start = scale.dp(AREA_PADDING),
                            end = scale.dp(AREA_PADDING),
                            bottom = scale.dp(AREA_PADDING),
                        )
                        .then(gestures),
                ) {
                    Board(columnOnTheLeft, scale, well)
                    SideColumn(columnOnTheLeft, palette, scale, score, hold, next)
                }
            }
        }
    }
}

/** The well's place in the gesture area. */
@Composable
private fun Board(columnOnTheLeft: Boolean, scale: SideScale, well: @Composable BoxScope.() -> Unit) {
    val left = if (columnOnTheLeft) DESIGN_WIDTH - BOARD_EDGE - BOARD_WIDTH else BOARD_EDGE
    Box(
        Modifier
            .offset(x = scale.dp(left - AREA_PADDING), y = scale.dp(BOARD_BELOW_HEADER))
            .requiredSize(scale.dp(BOARD_WIDTH), scale.dp(BOARD_WIDTH * 2)),
        contentAlignment = Alignment.Center,
        content = well,
    )
}

@Composable
private fun SideColumn(
    onTheLeft: Boolean,
    palette: Palette,
    scale: SideScale,
    score: State<SideScore>,
    hold: State<SideHold>,
    next: State<List<PieceType>>,
) {
    val left = if (onTheLeft) COLUMN_EDGE else DESIGN_WIDTH - COLUMN_EDGE - COLUMN_WIDTH
    Column(
        Modifier
            .offset(x = scale.dp(left - AREA_PADDING), y = scale.dp(COLUMN_BELOW_HEADER))
            .width(scale.dp(COLUMN_WIDTH))
            .wrapContentHeight(Alignment.Top, unbounded = true),
    ) {
        LiveHoldBox(hold, palette, scale)
        Spacer(Modifier.height(scale.dp(SECTION_GAP)))
        LiveNextColumn(next, palette, scale)
        Spacer(Modifier.height(scale.dp(SECTION_GAP)))
        LiveNumbers(score, palette, scale)
    }
}

/** The two smaller numbers: what the header does not show, with the level or the rows left. */
@Composable
private fun LiveNumbers(score: State<SideScore>, palette: Palette, scale: SideScale) {
    val current = score.value
    val left = current.linesLeft
    SideNumbers(
        first = if (left == null) SideNumber("LEVEL", "${current.level}") else SideNumber("SCORE", "${current.score}"),
        second = if (left == null) SideNumber("LINES", "${current.lines}") else SideNumber("LEFT", "$left"),
        palette = palette,
        scale = scale,
        modifier = Modifier.width(scale.dp(COLUMN_WIDTH)).height(scale.dp(NUMBERS_HEIGHT)),
    )
}
