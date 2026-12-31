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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackfall.ui.theme.Palette

/**
 * Covers the whole game screen while the game is paused: the title and the buttons "Resume",
 * "Restart" and "Quit to menu". Touches beside the buttons stop here, so nothing under the overlay
 * gets them. See APP.md section 6.
 */
@Composable
fun PauseOverlay(palette: Palette, onResume: () -> Unit, onRestart: () -> Unit, onQuit: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.85f))
            .pointerInput(Unit) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Paused", color = palette.text, fontSize = 28.sp)
            OverlayButton("Resume", onResume)
            OverlayButton("Restart", onRestart)
            OverlayButton("Quit to menu", onQuit)
        }
    }
}

@Composable
private fun OverlayButton(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.width(BUTTON_WIDTH)) { Text(label) }
}

private val BUTTON_WIDTH = 200.dp
