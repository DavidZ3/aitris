package dev.aitris.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aitris.data.LifetimeStats
import dev.aitris.data.StatsStore
import dev.aitris.data.piecesPerSecond
import dev.aitris.ui.theme.LocalPalette
import java.util.Locale

/** Test tag of each row of the statistics. */
internal const val STATS_ROW_TAG = "stats_row"

private const val MS_PER_MINUTE = 60_000L
private const val MINUTES_PER_HOUR = 60L

/** Whole minutes of [ms], cut off: `34 min` below an hour, `12 h 34 min` from then on. */
internal fun playTimeText(ms: Long): String {
    val minutes = ms / MS_PER_MINUTE
    val hours = minutes / MINUTES_PER_HOUR
    return if (hours == 0L) "$minutes min" else "$hours h ${minutes % MINUTES_PER_HOUR} min"
}

/** [value] with 2 decimals and a point, rounded half up, or `-` for null. */
internal fun piecesPerSecondText(value: Double?): String =
    if (value == null) "-" else String.format(Locale.ROOT, "%.2f", value)

/**
 * The lifetime statistics, one row per number. No rows are shown until [store] has answered. The
 * rows scroll; the title and "Back" stay. See APP.md section 10.
 */
@Composable
fun StatsScreen(onBack: () -> Unit, store: StatsStore) {
    val palette = LocalPalette.current
    val stats by store.stats.collectAsStateWithLifecycle(initialValue = null as LifetimeStats?)

    Column(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Statistics", color = palette.text, fontSize = 28.sp)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            stats?.let { StatRows(it) }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun StatRows(stats: LifetimeStats) {
    StatRow("Games played", stats.gamesPlayed.toString())
    StatRow("Best score", stats.bestScore.toString())
    StatRow("Total score", stats.totalScore.toString())
    StatRow("Lines", stats.totalLines.toString())
    StatRow("Singles", stats.singles.toString())
    StatRow("Doubles", stats.doubles.toString())
    StatRow("Triples", stats.triples.toString())
    StatRow("Quads", stats.quads.toString())
    StatRow("Pieces", stats.totalPieces.toString())
    StatRow("Play time", playTimeText(stats.totalPlayMs))
    StatRow("Pieces per second", piecesPerSecondText(stats.piecesPerSecond()))
}

/** One number, read out together with its label. A long label wraps beside the value. */
@Composable
private fun StatRow(label: String, value: String) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(STATS_ROW_TAG)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = palette.textMuted, fontSize = 14.sp)
        Text(value, color = palette.text, fontSize = 14.sp)
    }
}
