package dev.aitris.ui.menu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import dev.aitris.BuildConfig
import dev.aitris.engine.GameMode
import dev.aitris.ui.theme.LocalPalette

/**
 * The main menu shown at launch: Continue (only when [hasSavedGame]), Play, High scores, Statistics
 * and Settings, with the version of the app in the bottom right corner.
 * "Play" opens the mode picker over the menu, and [onPlay] gets the chosen mode. The picker shows
 * [startLevel], gives each changed one to [onStartLevel] and the one to keep to [onSaveStartLevel]. See
 * APP.md section 11.
 *
 * @param leaving true while another screen is opening over the menu. If the menu comes back before
 *   that has finished, the picker is closed.
 */
@Composable
fun MenuScreen(
    onPlay: (GameMode) -> Unit,
    onScores: () -> Unit,
    onStats: () -> Unit,
    onSettings: () -> Unit,
    hasSavedGame: Boolean,
    onContinue: () -> Unit,
    startLevel: Int?,
    onStartLevel: (Int) -> Unit,
    onSaveStartLevel: (Int) -> Unit,
    leaving: Boolean = false,
) {
    // Not saveable: navigation would restore it, and the picker would be open again after a game.
    var picking by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    // A menu that comes back before its transition has ended was never disposed: close the picker.
    LaunchedEffect(leaving) {
        if (left && !leaving) picking = false
        left = leaving
    }
    BackHandler(enabled = picking) { picking = false }
    Box(Modifier.fillMaxSize()) {
        MenuButtons(hasSavedGame, onContinue, onPlay = { picking = true }, onScores, onStats, onSettings)
        if (picking) {
            ModePicker(
                startLevel,
                onStartLevel,
                onMode = onPlay,
                onBack = { picking = false },
                onSaveLevel = onSaveStartLevel,
            )
        } else {
            VersionLabel(Modifier.align(Alignment.BottomEnd))
        }
    }
}

/** The title and the menu's buttons. */
@Composable
private fun MenuButtons(
    hasSavedGame: Boolean,
    onContinue: () -> Unit,
    onPlay: () -> Unit,
    onScores: () -> Unit,
    onStats: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(LocalPalette.current.background),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("AiTris", color = LocalPalette.current.accent, fontSize = 40.sp)
        Spacer(Modifier.height(32.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ContinueSlot(hasSavedGame, onContinue)
            Button(onClick = onPlay, modifier = Modifier.width(240.dp)) { Text("Play") }
            Button(onClick = onScores, modifier = Modifier.width(240.dp)) { Text("High scores") }
            Button(onClick = onStats, modifier = Modifier.width(240.dp)) { Text("Statistics") }
            Button(onClick = onSettings, modifier = Modifier.width(240.dp)) { Text("Settings") }
        }
    }
}

/** The version of this build, which matches the number of its release. */
@Composable
private fun VersionLabel(modifier: Modifier) {
    Text(
        "v${BuildConfig.VERSION_NAME}",
        color = LocalPalette.current.version,
        fontSize = 11.sp,
        modifier = modifier.safeDrawingPadding().padding(end = 16.dp, bottom = 8.dp),
    )
}

/**
 * The place of "Continue". It has the height of the button also when there is nothing to continue, so
 * that nothing else on the menu moves when the button appears. Without a saved game it is empty.
 */
@Composable
private fun ContinueSlot(hasSavedGame: Boolean, onContinue: () -> Unit) {
    // The height a Button with a one-line label takes: its label and padding, or the touch target.
    val padding = ButtonDefaults.ContentPadding.calculateTopPadding() +
        ButtonDefaults.ContentPadding.calculateBottomPadding()
    val labelHeight = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() }
    val height = max(LocalMinimumInteractiveComponentSize.current, labelHeight + padding)
    Box(Modifier.heightIn(min = height), contentAlignment = Alignment.Center) {
        if (hasSavedGame) {
            Button(onClick = onContinue, modifier = Modifier.width(240.dp)) { Text("Continue") }
        }
    }
}
