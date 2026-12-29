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
            val text = gameOverText(snapshot, summary)
            Text(text.title, color = palette.text, fontSize = 28.sp)
            Text(text.result, color = palette.accent, fontSize = 40.sp)
            Text(text.detail, color = palette.textMuted)
            text.note?.let { Text(it, color = palette.accent, fontSize = 18.sp) }
            Button(onClick = onPlayAgain, modifier = Modifier.width(BUTTON_WIDTH)) { Text("Play again") }
            Button(onClick = onMenu, modifier = Modifier.width(BUTTON_WIDTH)) { Text("Menu") }
        }
    }
}

private val BUTTON_WIDTH = 200.dp
