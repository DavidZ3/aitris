package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.aitris.engine.GameSnapshot
import dev.aitris.ui.hudTimeText
import dev.aitris.ui.theme.Palette

/** The numbers of the side layout but for the running time: two equal values show the same. */
internal data class SideScore(val score: Long, val level: Int, val lines: Int, val linesLeft: Int?) {
    /** A game with a goal (Sprint, Cheese) is about its time, the others about their score. */
    val timed: Boolean get() = linesLeft != null
}

/** The part of this snapshot that the numbers beside and above the board show. */
internal fun GameSnapshot.toSideScore() = SideScore(score, level, lines, linesLeft)

/**
 * The header of the side layout, at the bottom of its band: the main number large (the score, or the
 * running time of a game with a goal) and the pause button over the column, left of the number when
 * [pauseOnTheLeft]. The time is passed on unread, so that only its own text follows it.
 */
@Composable
internal fun SideHeader(
    score: State<SideScore>,
    pauseOnTheLeft: Boolean,
    palette: Palette,
    scale: SideScale,
    elapsedMs: () -> Long,
    onPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.padding(horizontal = scale.dp(PAUSE_EDGE)), verticalAlignment = Alignment.Bottom) {
        if (pauseOnTheLeft) PauseCell(palette, scale, onPause)
        Box(
            Modifier
                .weight(1f)
                .height(scale.dp(HEADER_CONTENT))
                .padding(start = scale.dp(if (pauseOnTheLeft) 4f else 7f), end = scale.dp(if (pauseOnTheLeft) 7f else 4f)),
        ) {
            MainNumber(score, palette, scale, elapsedMs)
        }
        if (!pauseOnTheLeft) PauseCell(palette, scale, onPause)
    }
}

@Composable
private fun MainNumber(score: State<SideScore>, palette: Palette, scale: SideScale, elapsedMs: () -> Long) {
    val current = score.value
    Column {
        SmallLabel(if (current.timed) "TIME" else "SCORE", palette, scale, design = 11f)
        if (current.timed) {
            RunningTime(elapsedMs, palette, scale, Modifier.graphicsLayer().testTag(HUD_TIME_TAG))
        } else {
            LargeNumber(current.score.toString(), palette, scale, Modifier.graphicsLayer())
        }
    }
}

/** The only reader of [elapsedMs]; it recomposes when the text changes, ten times a second at most. */
@Composable
private fun RunningTime(elapsedMs: () -> Long, palette: Palette, scale: SideScale, modifier: Modifier) {
    val latest by rememberUpdatedState(elapsedMs)
    val text by remember { derivedStateOf { hudTimeText(latest()) } }
    LargeNumber(text, palette, scale, modifier)
}

@Composable
private fun LargeNumber(value: String, palette: Palette, scale: SideScale, modifier: Modifier) {
    Text(
        value,
        modifier = modifier,
        color = palette.text,
        fontSize = scale.sp(36f),
        lineHeight = scale.sp(HEADER_CONTENT - 14f),
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        style = TextStyle(fontFeatureSettings = "tnum"),
    )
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
