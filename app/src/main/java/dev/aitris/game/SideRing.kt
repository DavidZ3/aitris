package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import dev.aitris.engine.GameMode
import dev.aitris.ui.theme.Palette

/** Test tag of the progress ring in the column. */
internal const val RING_TAG = "ring"

internal const val RING_SIZE = 59f
private const val RING_STROKE = 5f

/** A level rises with every ten lines (ENGINE.md section 10). */
private const val LINES_PER_LEVEL = 10

/** What the ring shows: a number with its label, and how full the ring is, 0 to 1. */
internal data class RingState(val label: String, val value: Int, val progress: Float)

/**
 * The ring of a game in [mode]: Marathon has its level and the lines towards the next one, Sprint and
 * Cheese what is left of their [goal], filling up to it, and Zen its level, which never rises.
 */
internal fun ringState(mode: GameMode, level: Int, lines: Int, linesLeft: Int?, goal: Int?): RingState = when {
    linesLeft != null && goal != null -> RingState("LEFT", linesLeft, 1f - linesLeft.toFloat() / goal)
    mode == GameMode.ZEN -> RingState("LEVEL", level, 0f)
    else -> RingState("LEVEL", level, (lines % LINES_PER_LEVEL) / LINES_PER_LEVEL.toFloat())
}

/** A number in a ring that fills with the progress. It is drawn again only when [state] changes. */
@Composable
internal fun ProgressRing(state: RingState, palette: Palette, scale: SideScale) {
    Box(
        Modifier
            .size(scale.dp(RING_SIZE))
            .graphicsLayer()
            .testTag(RING_TAG)
            .semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.width * RING_STROKE / RING_SIZE
            val arc = Size(size.width - stroke, size.height - stroke)
            drawCircle(palette.wellBackground, radius = arc.width / 2)
            drawCircle(palette.ringTrack, radius = arc.width / 2, style = Stroke(stroke))
            drawArc(
                color = palette.accent,
                startAngle = -90f,
                sweepAngle = 360f * state.progress,
                useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = arc,
                style = Stroke(stroke),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SmallLabel(state.label, palette, scale)
            Text(
                state.value.toString(),
                color = palette.text,
                fontSize = scale.sp(22f),
                lineHeight = scale.sp(26f),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}
