package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

private val COLUMN_GAP = 4.dp

/**
 * The well with the column of next pieces beside it, left of it when [onTheLeft]. The well gets all
 * the room the column leaves, the two are centered as one, and the column starts level with the top
 * of the well, where the pieces appear. What [well] draws over the well is centered on the well.
 */
@Composable
internal fun WellWithNext(
    onTheLeft: Boolean,
    well: @Composable BoxScope.() -> Unit,
    column: @Composable () -> Unit,
) {
    Layout(
        contents = listOf({ Box(contentAlignment = Alignment.Center, content = well) }, column),
        modifier = Modifier.fillMaxSize(),
    ) { (wells, columns), constraints ->
        val columnWidth = NEXT_COLUMN_WIDTH.roundToPx()
        val beside = columnWidth + COLUMN_GAP.roundToPx()
        val placedWell = wells.single().measure(
            Constraints(
                maxWidth = (constraints.maxWidth - beside).coerceAtLeast(0),
                maxHeight = constraints.maxHeight,
            ),
        )
        val placedColumn = columns.single().measure(
            Constraints(minWidth = columnWidth, maxWidth = columnWidth, minHeight = placedWell.height, maxHeight = placedWell.height),
        )
        val left = (constraints.maxWidth - placedWell.width - beside) / 2
        val top = (constraints.maxHeight - placedWell.height) / 2
        layout(constraints.maxWidth, constraints.maxHeight) {
            placedWell.place(if (onTheLeft) left + beside else left, top)
            placedColumn.place(if (onTheLeft) left else left + placedWell.width + beside - columnWidth, top)
        }
    }
}
