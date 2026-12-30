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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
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
 * [PauseOverlay]. For the first [BUTTONS_CLOSED_MS] the buttons get no touches either, so a tap meant
 * for the board cannot leave the result. See APP.md section 6.
 */
@Composable
fun GameOverOverlay(
    snapshot: GameSnapshot,
    summary: GameOverSummary,
    palette: Palette,
    onPlayAgain: () -> Unit,
    onMenu: () -> Unit,
) {
    val buttonsOpen = rememberButtonsOpen()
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
        // Over the buttons, not `enabled = false`, so that they look the same. A finger that goes down
        // here stays with this box, so it clicks nothing when it lifts after the box has gone.
        if (!buttonsOpen) Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
}

/** False for [BUTTONS_CLOSED_MS] of frame time after the caller appears, then true for good. */
@Composable
private fun rememberButtonsOpen(): Boolean {
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        var now = withFrameMillis { it }
        val opensAt = now + BUTTONS_CLOSED_MS
        while (now < opensAt) now = withFrameMillis { it }
        open = true
    }
    return open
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

/** How long the buttons ignore touches after the overlay appears. */
private const val BUTTONS_CLOSED_MS = 600L
