package dev.stackfall.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackfall.data.GameOverSummary
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.ui.theme.Palette

/**
 * Covers the whole game screen after a game: the result, what [summary] adds to it,
 * and the buttons "Play again" and "Menu". Touches beside the buttons stop here, as in
 * [PauseOverlay]. See APP.md section 6.
 */
@Composable
fun GameOverOverlay(
    snapshot: GameSnapshot,
    summary: GameOverSummary,
    palette: Palette,
    onPlayAgain: () -> Unit,
    onMenu: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.85f))
            .pointerInput(Unit) {}
            .testTag("gameOverOverlay"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Game over", color = palette.text, fontSize = 28.sp)
            Text("${snapshot.score}", color = palette.accent, fontSize = 40.sp)
            Text("Level ${snapshot.level}  ·  ${snapshot.lines} lines", color = palette.textMuted)
            SummaryLines(summary, palette)
            Button(onClick = onPlayAgain, modifier = Modifier.width(BUTTON_WIDTH)) { Text("Play again") }
            Button(onClick = onMenu, modifier = Modifier.width(BUTTON_WIDTH)) { Text("Menu") }
        }
    }
}

/** The lines a [summary] adds under the result. A new kind of summary gets its lines here. */
@Composable
private fun SummaryLines(summary: GameOverSummary, palette: Palette) {
    when (summary) {
        GameOverSummary.None -> Unit
        is GameOverSummary.Score -> summary.rank?.let {
            Text("New high score! #$it", color = palette.accent, fontSize = 18.sp)
        }
    }
}

private val BUTTON_WIDTH = 200.dp
