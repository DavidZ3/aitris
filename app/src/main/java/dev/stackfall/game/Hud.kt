package dev.stackfall.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.stackfall.ui.hudTimeText
import dev.stackfall.ui.theme.Palette

/** Test tag of the running time. */
internal const val HUD_TIME_TAG = "hudTime"

/**
 * Score, level and lines. Each value sits under its label, labels in the muted color. When [timeMs]
 * is given, the time it returns stands in place of the level; only the time itself reads it. The HUD
 * does not grow with a font scale above 1, because the top bar has no room for that.
 */
@Composable
fun Hud(
    score: Long,
    level: Int,
    lines: Int,
    palette: Palette,
    modifier: Modifier = Modifier,
    timeMs: (() -> Long)? = null,
) {
    WithoutLargerFonts {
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
            HudValue(label = "LINES", value = lines.toString(), palette = palette)
        }
    }
}

/** Shows [content] at a font scale of at most 1. A smaller scale stays as it is. */
@Composable
private fun WithoutLargerFonts(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val capped = Density(density.density, density.fontScale.coerceAtMost(1f))
    CompositionLocalProvider(LocalDensity provides capped, content = content)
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
