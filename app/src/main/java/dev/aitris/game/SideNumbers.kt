package dev.aitris.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import dev.aitris.ui.theme.Palette

/** Test tag of the two smaller numbers under the column. */
internal const val SIDE_NUMBERS_TAG = "sideNumbers"

/** One of the smaller numbers with its label. */
internal data class SideNumber(val label: String, val value: String)

/**
 * Two of the smaller numbers, one over the other. How the progress to the next
 * level will be shown is open; it belongs here, without anything else of the layout changing.
 */
@Composable
internal fun SideNumbers(
    first: SideNumber,
    second: SideNumber,
    palette: Palette,
    scale: SideScale,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.graphicsLayer().testTag(SIDE_NUMBERS_TAG),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        listOf(first, second).forEach { (label, value) ->
            Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                SmallLabel(label, palette, scale)
                Text(
                    value,
                    color = palette.text,
                    fontSize = scale.sp(19f),
                    lineHeight = scale.sp(23f),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

/** The muted label over a number. */
@Composable
internal fun SmallLabel(text: String, palette: Palette, scale: SideScale, design: Float = 10f) {
    Text(
        text,
        color = palette.textMuted,
        fontSize = scale.sp(design),
        lineHeight = scale.sp(14f),
        letterSpacing = scale.sp(1f),
        maxLines = 1,
        softWrap = false,
    )
}
