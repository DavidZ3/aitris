package dev.aitris.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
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
        val size = if (number.value.length > 5) 14f else 20f
        LabelOverNumber(number.label, size, PANEL_LABEL_GAP, palette, scale) {
            SideNumberText(number.value, size, palette, scale)
        }
    }
}
