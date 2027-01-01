package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

private val COLUMN_GAP = 4.dp

/** How far the column reaches into the screen's padding, so that the well does not pay for all of its width. */
private val OVERHANG = 4.dp

/**
 * The well with the column of hold and next pieces beside it, left of it when [onTheLeft]. The well
 * gets all the width the column leaves, and both start at the top, so that the height left over is
 * below them. A column that is higher than the well is drawn smaller, to end where the well ends.
 * What [well] draws over the well is centered on the well.
 */
@Composable
internal fun WellWithColumn(
    onTheLeft: Boolean,
    well: @Composable BoxScope.() -> Unit,
    column: @Composable () -> Unit,
) {
    Layout(
        contents = listOf({ Box(contentAlignment = Alignment.Center, content = well) }, column),
        modifier = Modifier.fillMaxSize(),
    ) { (wells, columns), constraints ->
        val columnWidth = SIDE_COLUMN_WIDTH.roundToPx()
        val gap = COLUMN_GAP.roundToPx()
        val overhang = OVERHANG.roundToPx()
        val beside = columnWidth + gap - overhang
        val placedWell = wells.single().measure(
            Constraints(
                maxWidth = (constraints.maxWidth - beside).coerceAtLeast(0),
                maxHeight = constraints.maxHeight,
            ),
        )
        val placedColumn = columns.single().measure(Constraints(minWidth = columnWidth, maxWidth = columnWidth))
        val left = (constraints.maxWidth - placedWell.width - beside) / 2
        val scale = (placedWell.height.toFloat() / placedColumn.height).coerceAtMost(1f)
        val columnLeft = if (onTheLeft) left - overhang else left + placedWell.width + gap
        layout(constraints.maxWidth, constraints.maxHeight) {
            placedWell.place(if (onTheLeft) left + beside else left, 0)
            placedColumn.placeWithLayer(columnLeft, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(if (onTheLeft) 0f else 1f, 0f)
            }
        }
    }
}
