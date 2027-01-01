package dev.aitris.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.aitris.engine.GameMode
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.Palette

private const val SECTION_GAP = 10f
private const val RING_ABOVE = 12f

/** The column is level with the board's outline, which reaches this far beyond it. */
private const val OUTLINE_OUTSIDE = 1f

/** What the side layout shows of a game: each part reads the state it shows, and no other. */
internal class SideGame(
    val mode: GameMode,
    val goal: Int?,
    val score: State<SideScore>,
    val hold: State<SideHold>,
    val next: State<List<PieceType>>,
    val elapsedMs: () -> Long,
    val best: State<Long?>,
)

/**
 * The game screen with the pieces beside the board: a header band, under it the well and the column of
 * hold, next, the progress ring and one more number, left of the well when [columnOnTheLeft], and a
 * low band at the bottom. It is the design of APP.md section 6 as [sideFit] lays it on this screen.
 * The gesture area is everything under the header, but for [AREA_PADDING] at the sides and [BELOW_BOARD]
 * at the bottom; [modifier] goes on it.
 * [well] is put in the well's place with the number of rows it shows.
 */
@Composable
internal fun SideLayout(
    columnOnTheLeft: Boolean,
    palette: Palette,
    game: SideGame,
    onPause: () -> Unit,
    modifier: Modifier,
    well: @Composable BoxScope.(rows: Int) -> Unit,
) {
    WithoutLargerFonts {
        InsideInsets(Modifier.fillMaxSize().background(palette.background)) { fit ->
            SideBackground(fit, palette)
            val scale = SideScale(fit.scale)
            Column(Modifier.width(scale.dp(DESIGN_WIDTH)).fillMaxHeight()) {
                SideHeader(
                    score = game.score,
                    best = game.best,
                    pauseOnTheLeft = columnOnTheLeft,
                    palette = palette,
                    scale = scale,
                    elapsedMs = game.elapsedMs,
                    onPause = onPause,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(fit.headerBottom.dp)
                        .testTag("topBar"),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(
                            start = scale.dp(AREA_PADDING),
                            end = scale.dp(AREA_PADDING),
                            bottom = scale.dp(BELOW_BOARD),
                        )
                        .then(modifier),
                ) {
                    Board(columnOnTheLeft, fit.rows, scale) { well(fit.rows) }
                    SideColumn(columnOnTheLeft, fit.rows, palette, scale, game)
                }
            }
        }
    }
}

/**
 * [content] between the insets, with the fit of the design there. The top inset is what the padding
 * for it takes away, so that an inset a parent has used up counts for nothing.
 */
@Composable
private fun InsideInsets(modifier: Modifier, content: @Composable (SideFit) -> Unit) {
    BoxWithConstraints(modifier) {
        val screen = maxHeight
        val top = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        BoxWithConstraints(Modifier.fillMaxSize().then(top)) {
            val topInset = screen - maxHeight
            val rest = Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            )
            BoxWithConstraints(Modifier.fillMaxSize().then(rest), contentAlignment = Alignment.TopCenter) {
                content(sideFit(maxWidth.value, maxHeight.value, topInset.value))
            }
        }
    }
}

/** The well's place in the gesture area. */
@Composable
private fun Board(columnOnTheLeft: Boolean, rows: Int, scale: SideScale, well: @Composable BoxScope.() -> Unit) {
    val left = if (columnOnTheLeft) DESIGN_WIDTH - BOARD_EDGE - BOARD_WIDTH else BOARD_EDGE
    Box(
        Modifier
            .offset(x = scale.dp(left - AREA_PADDING), y = scale.dp(BOARD_BELOW_HEADER))
            .requiredSize(scale.dp(BOARD_WIDTH), scale.dp(rows * BOARD_CELL)),
        contentAlignment = Alignment.Center,
        content = well,
    )
}

/** The column, level with the top and the bottom of the board. The last panel takes what is left. */
@Composable
private fun SideColumn(onTheLeft: Boolean, rows: Int, palette: Palette, scale: SideScale, game: SideGame) {
    val left = if (onTheLeft) COLUMN_EDGE else DESIGN_WIDTH - COLUMN_EDGE - COLUMN_WIDTH
    Column(
        Modifier
            .offset(x = scale.dp(left - AREA_PADDING), y = scale.dp(BOARD_BELOW_HEADER - OUTLINE_OUTSIDE))
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .requiredSize(scale.dp(COLUMN_WIDTH), scale.dp(rows * BOARD_CELL + 2 * OUTLINE_OUTSIDE)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        LiveHoldPanel(game.hold, palette, scale)
        Spacer(Modifier.height(scale.dp(SECTION_GAP)))
        LiveNextColumn(game.next, palette, scale)
        Spacer(Modifier.height(scale.dp(RING_ABOVE)))
        LiveRing(game, palette, scale)
        Spacer(Modifier.height(scale.dp(SECTION_GAP)))
        LiveNumber(game.score, palette, scale, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun LiveRing(game: SideGame, palette: Palette, scale: SideScale) {
    val current = game.score.value
    val state = ringState(game.mode, current.level, current.lines, current.linesLeft, game.goal)
    ProgressRing(state, palette, scale)
}

/** The number under the ring: the lines, or the score where the header shows the time. */
@Composable
private fun LiveNumber(score: State<SideScore>, palette: Palette, scale: SideScale, modifier: Modifier) {
    val current = score.value
    val number = if (current.timed) {
        SideNumber("SCORE", current.score.toString())
    } else {
        SideNumber("LINES", current.lines.toString())
    }
    SideNumberPanel(number, palette, scale, modifier)
}
