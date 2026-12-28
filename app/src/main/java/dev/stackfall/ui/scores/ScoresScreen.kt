package dev.stackfall.ui.scores

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreRepository
import dev.stackfall.data.HighScoreStore
import dev.stackfall.data.dataStore
import dev.stackfall.ui.theme.DuskPalette
import java.time.Instant
import java.time.ZoneId

/** Test tag of each row of the high score list. */
internal const val SCORE_ROW_TAG = "score_row"

// Column widths are in sp so that they grow with the font size and the columns stay aligned.
private val RANK_WIDTH = 24.sp
private val LEVEL_MIN_WIDTH = 30.sp
private val LINES_MIN_WIDTH = 62.sp

/**
 * The high score table, in the order the store keeps it. Until the store has emitted, neither the
 * list nor the empty text is shown. [store] defaults to the repository over the app's DataStore;
 * tests pass their own. See APP.md section 10.
 */
@Composable
fun ScoresScreen(onBack: () -> Unit, store: HighScoreStore? = null) {
    val context = LocalContext.current
    val actualStore = store ?: remember { HighScoreRepository(context.applicationContext.dataStore) }
    val scores by actualStore.scores.collectAsStateWithLifecycle(initialValue = null as List<HighScore>?)

    Column(
        Modifier
            .fillMaxSize()
            .background(DuskPalette.background)
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("High scores", color = DuskPalette.text, fontSize = 28.sp)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val loaded = scores
            if (loaded != null && loaded.isEmpty()) {
                Text("No scores yet", color = DuskPalette.textMuted)
            } else if (loaded != null) {
                ScoreList(loaded)
            }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun ScoreList(scores: List<HighScore>) {
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(scores) { index, score -> ScoreRow(rank = index + 1, score = score) }
    }
}

/** One table row: rank, score, level, lines and local date, read out as a single item. */
@Composable
private fun ScoreRow(rank: Int, score: HighScore) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(SCORE_ROW_TAG)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cell("$rank.", Modifier.width(RANK_WIDTH.toWidth()))
        Cell(score.score.toString(), Modifier.weight(1f), textAlign = TextAlign.End)
        Cell("L${score.level}", Modifier.widthIn(min = LEVEL_MIN_WIDTH.toWidth()), TextAlign.End)
        Cell("${score.lines} lines", Modifier.widthIn(min = LINES_MIN_WIDTH.toWidth()), TextAlign.End)
        Cell(localDate(score.epochMillis))
    }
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
