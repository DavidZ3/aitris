package dev.stackfall.ui.scores

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stackfall.data.DailyScore
import dev.stackfall.data.DailyScoreStore
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreRepository
import dev.stackfall.data.HighScoreStore
import dev.stackfall.data.SprintResult
import dev.stackfall.data.SprintTimeStore
import dev.stackfall.data.dataStore
import dev.stackfall.ui.linesText
import dev.stackfall.ui.theme.DuskPalette
import dev.stackfall.ui.timeText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Test tag of each row of the high score list. */
internal const val SCORE_ROW_TAG = "score_row"

// Column widths are in sp so that they grow with the font size and the columns stay aligned.
private val RANK_WIDTH = 24.sp
private val LEVEL_MIN_WIDTH = 30.sp
private val LINES_MIN_WIDTH = 62.sp

/** A tab label shrinks from its usual size rather than wrap: three tabs are narrow with large fonts. */
private val TAB_LABEL_SIZE = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp, stepSize = 0.5.sp)

/** One tab of the screen: its label, and the table it shows while it is chosen. */
private class ScoreTab(val title: String, val content: @Composable () -> Unit)

/**
 * The high score table, in the order the store keeps it. With [sprintTimes] or [daily] there are
 * tabs: that table, then the best Sprint times, then the best score of each day, as far as their
 * stores are given. Until a store has emitted, neither its list nor its empty text is shown.
 * [store] defaults to the repository over the app's DataStore; tests pass their own. See APP.md
 * section 10.
 */
@Composable
fun ScoresScreen(
    onBack: () -> Unit,
    store: HighScoreStore? = null,
    sprintTimes: SprintTimeStore? = null,
    daily: DailyScoreStore? = null,
) {
    val context = LocalContext.current
    val actualStore = store ?: remember { HighScoreRepository(context.applicationContext.dataStore) }
    val tabs = buildList {
        add(ScoreTab("Marathon") { MarathonTable(actualStore) })
        if (sprintTimes != null) add(ScoreTab("Sprint") { SprintTable(sprintTimes) })
        if (daily != null) add(ScoreTab("Daily") { DailyTable(daily) })
    }
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    // A kept choice can outlive its tab.
    val shown = chosen.coerceAtMost(tabs.lastIndex)

    Column(
        Modifier
            .fillMaxSize()
            .background(DuskPalette.background)
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("High scores", color = DuskPalette.text, fontSize = 28.sp)
        if (tabs.size > 1) ScoreTabRow(tabs, shown, onChoose = { chosen = it })
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Keyed, so that nothing one table remembers is taken over by another.
            key(shown) { tabs[shown].content() }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScoreTabRow(tabs: List<ScoreTab>, chosen: Int, onChoose: (Int) -> Unit) {
    PrimaryTabRow(
        selectedTabIndex = chosen,
        modifier = Modifier.padding(top = 8.dp),
        containerColor = DuskPalette.background,
        contentColor = DuskPalette.text,
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                Modifier.tabIndicatorOffset(chosen, matchContentSize = true),
                width = Dp.Unspecified,
                color = DuskPalette.accent,
            )
        },
        divider = { HorizontalDivider(color = DuskPalette.wellBorder) },
    ) {
        tabs.forEachIndexed { index, tab ->
            Tab(
                selected = index == chosen,
                onClick = { onChoose(index) },
                text = { Text(tab.title, maxLines = 1, autoSize = TAB_LABEL_SIZE) },
                selectedContentColor = DuskPalette.accent,
                unselectedContentColor = DuskPalette.textMuted,
            )
        }
    }
}

@Composable
private fun MarathonTable(store: HighScoreStore) {
    val scores by store.scores.collectAsStateWithLifecycle(initialValue = null as List<HighScore>?)
    Table(scores, emptyText = "No scores yet") { rank, score -> ScoreRow(rank, score) }
}

@Composable
private fun SprintTable(store: SprintTimeStore) {
    val times by store.times.collectAsStateWithLifecycle(initialValue = null as List<SprintResult>?)
    Table(times, emptyText = "No times yet") { place, result -> SprintRow(place, result) }
}

@Composable
private fun DailyTable(store: DailyScoreStore) {
    val scores by store.scores.collectAsStateWithLifecycle(initialValue = null as List<DailyScore>?)
    Table(scores, emptyText = "No daily games yet") { _, score -> DailyRow(score) }
}

/** Nothing while [entries] is null (not loaded yet), [emptyText] for none, else one row for each. */
@Composable
private fun <T> Table(entries: List<T>?, emptyText: String, row: @Composable (place: Int, entry: T) -> Unit) {
    if (entries == null) return
    if (entries.isEmpty()) {
        Text(emptyText, color = DuskPalette.textMuted)
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(entries) { index, entry -> row(index + 1, entry) }
        }
    }
}

/** One table row: rank, score, level, lines and local date. */
@Composable
private fun ScoreRow(rank: Int, score: HighScore) {
    TableRow {
        Cell("$rank.", Modifier.width(RANK_WIDTH.toWidth()))
        Cell(score.score.toString(), Modifier.weight(1f), textAlign = TextAlign.End)
        Cell("L${score.level}", Modifier.widthIn(min = LEVEL_MIN_WIDTH.toWidth()), TextAlign.End)
        Cell(linesText(score.lines), Modifier.widthIn(min = LINES_MIN_WIDTH.toWidth()), TextAlign.End)
        Cell(localDate(score.epochMillis))
    }
}

/** One row of the Sprint table: place, time and local date. */
@Composable
private fun SprintRow(place: Int, result: SprintResult) {
    TableRow {
        Cell("$place.", Modifier.width(RANK_WIDTH.toWidth()))
        Cell(timeText(result.elapsedMs), Modifier.weight(1f), textAlign = TextAlign.End)
        Cell(localDate(result.epochMillis))
    }
}

/** One row of the daily table: the day and its best score. The day is a date without a time zone. */
@Composable
private fun DailyRow(score: DailyScore) {
    TableRow {
        Cell(LocalDate.ofEpochDay(score.epochDay).toString())
        Cell(score.score.toString(), Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

/** The cells of one row, read out as a single item. */
@Composable
private fun TableRow(cells: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(SCORE_ROW_TAG)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = cells,
    )
}

@Composable
private fun Cell(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(text, modifier, color = DuskPalette.text, fontSize = 14.sp, textAlign = textAlign)
}

/** This text size as a width at the current font scale. */
@Composable
private fun TextUnit.toWidth(): Dp = with(LocalDensity.current) { toDp() }

/** The date of [epochMillis] in the device's time zone, as `yyyy-MM-dd`. */
private fun localDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
