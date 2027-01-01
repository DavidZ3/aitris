package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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

/** Test tag of the last panel of the column, with a number. */
internal const val SIDE_NUMBERS_TAG = "sideNumbers"

/** One of the smaller numbers with its label. */
internal data class SideNumber(val label: String, val value: String)

/** The last panel of the column: a number with its label. */
@Composable
internal fun SideNumberPanel(number: SideNumber, palette: Palette, scale: SideScale, modifier: Modifier = Modifier) {
    Box(
        modifier
            .graphicsLayer()
            .testTag(SIDE_NUMBERS_TAG)
            .semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) { drawPanel(palette, size.width / COLUMN_WIDTH) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SmallLabel(number.label, palette, scale)
            Text(
                number.value,
                color = palette.text,
                fontSize = scale.sp(if (number.value.length > 5) 14f else 20f),
                lineHeight = scale.sp(24f),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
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
        letterSpacing = scale.sp(0.5f),
        maxLines = 1,
        softWrap = false,
    )
}
