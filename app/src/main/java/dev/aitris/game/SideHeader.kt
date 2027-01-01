package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.aitris.engine.GameSnapshot
import dev.aitris.ui.hudTimeText
import dev.aitris.ui.theme.Palette

internal const val MAIN_NUMBER_TAG = "mainNumber"
private const val MAIN_SIZE = 36f
internal const val BEST_TAG = "best"
private const val BEST_SIZE = 20f

/** The numbers of the side layout but for the running time: two equal values show the same. */
internal data class SideScore(val score: Long, val level: Int, val lines: Int, val linesLeft: Int?) {
    /** A game with a goal (Sprint, Cheese) is about its time, the others about their score. */
    val timed: Boolean get() = linesLeft != null
}

/** The part of this snapshot that the numbers beside and above the board show. */
internal fun GameSnapshot.toSideScore() = SideScore(score, level, lines, linesLeft)

/**
 * The header of the side layout, at the bottom of its band: the main number large (the score, or the
 * running time of a game with a goal), the [best] one small beside it, and the pause button over the
 * column, left of the numbers when
 * [pauseOnTheLeft]. The time is passed on unread, so that only its own text follows it.
 */
@Composable
internal fun SideHeader(
    score: State<SideScore>,
    best: State<Long?>,
    pauseOnTheLeft: Boolean,
    palette: Palette,
    scale: SideScale,
    elapsedMs: () -> Long,
    onPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.padding(horizontal = scale.dp(PAUSE_EDGE)), verticalAlignment = Alignment.Bottom) {
        if (pauseOnTheLeft) PauseCell(palette, scale, onPause)
        Row(
            Modifier
                .weight(1f)
                .height(scale.dp(HEADER_CONTENT))
                .padding(start = scale.dp(if (pauseOnTheLeft) 4f else 7f), end = scale.dp(if (pauseOnTheLeft) 7f else 4f)),
        ) {
            MainNumber(score, palette, scale, elapsedMs, Modifier.alignByBaseline())
            Spacer(Modifier.weight(1f))
            BestNumber(best, score, palette, scale, Modifier.alignByBaseline())
        }
        if (!pauseOnTheLeft) PauseCell(palette, scale, onPause)
    }
}

@Composable
private fun MainNumber(
    score: State<SideScore>,
    palette: Palette,
    scale: SideScale,
    elapsedMs: () -> Long,
    modifier: Modifier = Modifier,
) {
    val current = score.value
    LabelOverNumber(
        if (current.timed) "TIME" else "SCORE",
        MAIN_SIZE,
        HEADER_LABEL_GAP,
        palette,
        scale,
        modifier.testTag(MAIN_NUMBER_TAG),
        alignment = Alignment.Start,
        labelSize = 11f,
    ) {
        if (current.timed) {
            RunningTime(elapsedMs, palette, scale, Modifier.graphicsLayer().testTag(HUD_TIME_TAG))
        } else {
            SideNumberText(current.score.toString(), MAIN_SIZE, palette, scale, Modifier.graphicsLayer())
        }
    }
}

/** The best score or time when the game opened; nothing while there is none. */
@Composable
private fun BestNumber(best: State<Long?>, score: State<SideScore>, palette: Palette, scale: SideScale, modifier: Modifier) {
    val value = best.value ?: return
    val timed by remember(score) { derivedStateOf { score.value.timed } }
    LabelOverNumber(
        "BEST",
        BEST_SIZE,
        HEADER_LABEL_GAP,
        palette,
        scale,
        modifier.testTag(BEST_TAG).semantics(mergeDescendants = true) {},
        alignment = Alignment.End,
        labelSize = 11f,
    ) {
        SideNumberText(if (timed) hudTimeText(value) else value.toString(), BEST_SIZE, palette, scale)
    }
}

/** The only reader of [elapsedMs]; it recomposes when the text changes, ten times a second at most. */
@Composable
private fun RunningTime(elapsedMs: () -> Long, palette: Palette, scale: SideScale, modifier: Modifier) {
    val latest by rememberUpdatedState(elapsedMs)
    val text by remember { derivedStateOf { hudTimeText(latest()) } }
    SideNumberText(text, MAIN_SIZE, palette, scale, modifier)
}

/** The pause button. It is never lower than a touch target, also where the design is scaled down. */
@Composable
private fun PauseCell(palette: Palette, scale: SideScale, onPause: () -> Unit) {
    Box(
        Modifier
            .width(scale.dp(PAUSE_CELL_WIDTH))
            .height(scale.dp(HEADER_CONTENT))
            .requiredHeight(max(48.dp, scale.dp(HEADER_CONTENT)))
            .testTag("pauseButton")
            .clickable { onPause() }
            .semantics { contentDescription = "Pause" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(scale.dp(11f), scale.dp(16f))) {
            val bar = size.width * 3 / 11
            for (x in listOf(bar / 2, size.width - bar / 2)) {
                drawLine(palette.text, Offset(x, 0f), Offset(x, size.height), strokeWidth = bar)
            }
        }
    }
}
