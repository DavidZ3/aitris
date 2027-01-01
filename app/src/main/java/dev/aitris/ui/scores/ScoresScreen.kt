package dev.aitris.ui.scores

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aitris.data.BestTimeStore
import dev.aitris.data.CheeseResult
import dev.aitris.data.HighScore
import dev.aitris.data.HighScoreRepository
import dev.aitris.data.HighScoreStore
import dev.aitris.data.SprintResult
import dev.aitris.data.TimedResult
import dev.aitris.data.dataStore
import dev.aitris.ui.linesText
import dev.aitris.ui.piecesText
import dev.aitris.ui.theme.LocalPalette
import dev.aitris.ui.timeText
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

/** Test tag of each row of the high score list. */
internal const val SCORE_ROW_TAG = "score_row"

// Column widths are in sp so that they grow with the font size and the columns stay aligned.
private val RANK_WIDTH = 24.sp
private val LEVEL_MIN_WIDTH = 30.sp
private val LINES_MIN_WIDTH = 62.sp
private val PIECES_MIN_WIDTH = 72.sp

/** A tab label shrinks from its usual size rather than wrap: tabs are narrow with large fonts. */
private val TAB_LABEL_SIZE = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 14.sp, stepSize = 0.5.sp)

/** A cell shrinks in the same way when its row does not fit: a score, a time or a date never wraps. */
private val CELL_SIZE = 14.sp
private val CELL_AUTO_SIZE = TextAutoSize.StepBased(minFontSize = 4.sp, maxFontSize = CELL_SIZE, stepSize = 0.5.sp)
private val CELL_GAP = 8.dp

/** How wide a column is while every row fits. */
private sealed interface ColumnWidth {
    class Exactly(val width: TextUnit) : ColumnWidth

    class AtLeast(val width: TextUnit) : ColumnWidth

    /** As wide as its own text. */
    data object OfText : ColumnWidth

    /** What the other columns leave. */
    data object Rest : ColumnWidth
}

/** One column of a table: its width, and the [text] it shows for the entry at a place. */
private class TableColumn<T>(
    val width: ColumnWidth,
    val textAlign: TextAlign? = null,
    val text: (place: Int, entry: T) -> String,
)

/** Rank, score, level, lines and local date. */
private val MARATHON_COLUMNS = listOf<TableColumn<HighScore>>(
    TableColumn(ColumnWidth.Exactly(RANK_WIDTH)) { rank, _ -> "$rank." },
    TableColumn(ColumnWidth.Rest, TextAlign.End) { _, score -> score.score.toString() },
    TableColumn(ColumnWidth.AtLeast(LEVEL_MIN_WIDTH), TextAlign.End) { _, score -> "L${score.level}" },
    TableColumn(ColumnWidth.AtLeast(LINES_MIN_WIDTH), TextAlign.End) { _, score -> linesText(score.lines) },
    TableColumn(ColumnWidth.OfText) { _, score -> localDate(score.epochMillis) },
)

/** Place, time and local date. */
private val SPRINT_COLUMNS = listOf<TableColumn<SprintResult>>(
    TableColumn(ColumnWidth.Exactly(RANK_WIDTH)) { place, _ -> "$place." },
    TableColumn(ColumnWidth.Rest, TextAlign.End) { _, result -> timeText(result.elapsedMs) },
    TableColumn(ColumnWidth.OfText) { _, result -> localDate(result.epochMillis) },
)

/** Place, time, pieces and local date. */
private val CHEESE_COLUMNS = listOf<TableColumn<CheeseResult>>(
    TableColumn(ColumnWidth.Exactly(RANK_WIDTH)) { place, _ -> "$place." },
    TableColumn(ColumnWidth.Rest, TextAlign.End) { _, result -> timeText(result.elapsedMs) },
    TableColumn(ColumnWidth.AtLeast(PIECES_MIN_WIDTH), TextAlign.End) { _, result -> piecesText(result.pieces) },
    TableColumn(ColumnWidth.OfText) { _, result -> localDate(result.epochMillis) },
)

/** One tab of the screen: its label, and the table it shows while it is chosen. */
private class ScoreTab(val title: String, val content: @Composable () -> Unit)

/**
 * The high score table, in the order the store keeps it. With [sprintTimes] or [cheeseTimes]
 * there are tabs: that table, then the best times of each. Until a store has emitted, neither its list nor its empty text
 * is shown.
 * [store] defaults to the repository over the app's DataStore; tests pass their own. See APP.md
 * section 10.
 */
@Composable
fun ScoresScreen(
    onBack: () -> Unit,
    store: HighScoreStore? = null,
    sprintTimes: BestTimeStore<SprintResult>? = null,
    cheeseTimes: BestTimeStore<CheeseResult>? = null,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val actualStore = store ?: remember { HighScoreRepository(context.applicationContext.dataStore) }
    val tabs = buildList {
        add(ScoreTab("Marathon") { MarathonTable(actualStore) })
        if (sprintTimes != null) add(ScoreTab("Sprint") { TimesTable(sprintTimes, SPRINT_COLUMNS) })
        if (cheeseTimes != null) add(ScoreTab("Cheese") { TimesTable(cheeseTimes, CHEESE_COLUMNS) })
    }
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    // A kept choice can outlive its tab.
    val shown = chosen.coerceAtMost(tabs.lastIndex)

    Column(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("High scores", color = palette.text, fontSize = 28.sp)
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
    val palette = LocalPalette.current
    PrimaryTabRow(
        selectedTabIndex = chosen,
        modifier = Modifier.padding(top = 8.dp),
        containerColor = palette.background,
        contentColor = palette.text,
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                Modifier.tabIndicatorOffset(chosen, matchContentSize = true),
                width = Dp.Unspecified,
                color = palette.accent,
            )
        },
        divider = { HorizontalDivider(color = palette.wellBorder) },
    ) {
        tabs.forEachIndexed { index, tab ->
            Tab(
                selected = index == chosen,
                onClick = { onChoose(index) },
                text = { Text(tab.title, maxLines = 1, autoSize = TAB_LABEL_SIZE) },
                selectedContentColor = palette.accent,
                unselectedContentColor = palette.textMuted,
            )
        }
    }
}

@Composable
private fun MarathonTable(store: HighScoreStore) {
    val scores by store.scores.collectAsStateWithLifecycle(initialValue = null as List<HighScore>?)
    Table(scores, emptyText = "No scores yet", MARATHON_COLUMNS)
}

@Composable
private fun <T : TimedResult> TimesTable(store: BestTimeStore<T>, columns: List<TableColumn<T>>) {
    val times by store.times.collectAsStateWithLifecycle(initialValue = null as List<T>?)
    Table(times, emptyText = "No times yet", columns)
}

/** Nothing while [entries] is null (not loaded yet), [emptyText] for none, else one row for each. */
@Composable
private fun <T> Table(entries: List<T>?, emptyText: String, columns: List<TableColumn<T>>) {
    if (entries == null) return
    if (entries.isEmpty()) {
        Text(emptyText, color = LocalPalette.current.textMuted)
    } else {
        // The width is known before the rows are composed, so they never show at another size.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val shrunk = shrunkWidths(entries, columns, maxWidth)
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(entries) { index, entry ->
                    TableRow {
                        columns.forEachIndexed { number, column ->
                            val modifier = if (column.width == ColumnWidth.Rest) {
                                Modifier.weight(1f)
                            } else {
                                Modifier.columnWidth(column.width, shrunk?.get(number))
                            }
                            Cell(column.text(index + 1, entry), modifier, column.textAlign)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Null while the widest texts of the columns fit side by side in [available]. Otherwise a width for
 * each column, all cut by the same share: the cells shrink to it, and the columns stay aligned.
 */
@Composable
private fun <T> shrunkWidths(entries: List<T>, columns: List<TableColumn<T>>, available: Dp): List<Dp>? {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontSize = CELL_SIZE)
    val density = LocalDensity.current
    return remember(entries, columns, available, style, density, measurer) {
        with(density) {
            val wanted = columns.map { column ->
                val widest = entries.indices.maxOf {
                    val text = column.text(it + 1, entries[it])
                    measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
                }
                val least = when (val width = column.width) {
                    is ColumnWidth.Exactly -> width.width.toPx()
                    is ColumnWidth.AtLeast -> width.width.toPx()
                    ColumnWidth.OfText, ColumnWidth.Rest -> 0f
                }
                max(least, widest.toFloat())
            }
            val room = available.toPx() - CELL_GAP.toPx() * (columns.size - 1)
            val total = wanted.sum()
            if (total <= room) null else wanted.map { (it * room / total).toDp() }
        }
    }
}

/** The width of a column other than the rest one: [shrunk] when the table does not fit, else its own. */
@Composable
private fun Modifier.columnWidth(width: ColumnWidth, shrunk: Dp?): Modifier = when {
    shrunk != null -> width(shrunk)
    width is ColumnWidth.Exactly -> width(width.width.toWidth())
    width is ColumnWidth.AtLeast -> widthIn(min = width.width.toWidth())
    else -> this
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
        horizontalArrangement = Arrangement.spacedBy(CELL_GAP),
        verticalAlignment = Alignment.CenterVertically,
        content = cells,
    )
}

@Composable
private fun Cell(text: String, modifier: Modifier, textAlign: TextAlign?) {
    Text(text, modifier, LocalPalette.current.text, textAlign = textAlign, maxLines = 1, autoSize = CELL_AUTO_SIZE)
}

/** This text size as a width at the current font scale. */
@Composable
private fun TextUnit.toWidth(): Dp = with(LocalDensity.current) { toDp() }

/** The date of [epochMillis] in the device's time zone, as `yyyy-MM-dd`. */
private fun localDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
