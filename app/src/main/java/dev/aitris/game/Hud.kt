package dev.aitris.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import dev.aitris.ui.hudTimeText
import dev.aitris.ui.theme.Palette

/** Test tag of the running time. */
internal const val HUD_TIME_TAG = "hudTime"

/**
 * Score, level and lines. Each value sits under its label, labels in the muted color. When
 * [linesLeft] is given, it stands in place of the lines, labelled "LEFT". When [timeMs] is given, the
 * time it returns stands in place of the level; only the time itself reads it. It has no font scale
 * limit of its own: the top bar caps everything in it.
 */
@Composable
fun Hud(
    score: Long,
    level: Int,
    lines: Int,
    palette: Palette,
    modifier: Modifier = Modifier,
    timeMs: (() -> Long)? = null,
    linesLeft: Int? = null,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        HudValue(label = "SCORE", value = score.toString(), palette = palette)
        if (timeMs == null) {
            HudValue(label = "LEVEL", value = level.toString(), palette = palette)
        } else {
            HudTime(timeMs, palette)
        }
        HudValue(
            label = if (linesLeft == null) "LINES" else "LEFT",
            value = (linesLeft ?: lines).toString(),
            palette = palette,
        )
    }
}

@Composable
private fun HudValue(label: String, value: String, palette: Palette) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HudLabel(label, palette)
        HudNumber(value, palette)
    }
}

/** The "TIME" column. Its number has a layer of its own, so a new time draws nothing else again. */
@Composable
private fun HudTime(timeMs: () -> Long, palette: Palette) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HudLabel("TIME", palette)
        TimeNumber(timeMs, palette, Modifier.graphicsLayer().testTag(HUD_TIME_TAG))
    }
}

/**
 * The only reader of [timeMs]. It recomposes when the text changes, not with every millisecond, and
 * it asks for no frames: a game that stands still leaves it alone.
 */
@Composable
private fun TimeNumber(timeMs: () -> Long, palette: Palette, modifier: Modifier) {
    val latestTime by rememberUpdatedState(timeMs)
    val text by remember { derivedStateOf { hudTimeText(latestTime()) } }
    HudNumber(text, palette, modifier)
}

@Composable
private fun HudLabel(label: String, palette: Palette) {
    Text(
        text = label,
        color = palette.textMuted,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun HudNumber(value: String, palette: Palette, modifier: Modifier = Modifier) {
    Text(
        text = value,
        modifier = modifier,
        color = palette.text,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        maxLines = 1,
        softWrap = false,
        style = TextStyle(fontFeatureSettings = "tnum"),
    )
}
