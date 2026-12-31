package dev.stackfall.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackfall.data.DailyScore
import dev.stackfall.engine.GameMode
import dev.stackfall.ui.theme.DuskPalette
import kotlinx.coroutines.delay

/** Test tag of the mode picker. */
internal const val MODE_PICKER_TAG = "modePicker"

/** The modes a player can choose, top to bottom, with their button labels. */
private val MODES = listOf(
    GameMode.MARATHON to "Marathon",
    GameMode.SPRINT to "Sprint 40",
    GameMode.DAILY to "Daily challenge",
    GameMode.ZEN to "Zen",
)

private val BUTTON_WIDTH = 240.dp

/** Narrower sides than a button's default, so that the longest label stays on one line with large fonts. */
private val BUTTON_PADDING = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

/** Test tag of the line under "Daily challenge". */
internal const val DAILY_BEST_TAG = "dailyBest"

/** The line under "Daily challenge"; null while [scores] have not loaded. */
internal fun dailyBestText(scores: List<DailyScore>?, today: Long): String? {
    if (scores == null) return null
    val best = scores.firstOrNull { it.epochDay == today }
    return if (best == null) "Not played yet" else "Best today: ${best.score}"
}

/**
 * Covers the menu and asks for the mode of a new game: one button per mode, then "Back". The cover is
 * opaque, so nothing of the menu shows, and touches beside the buttons stop here. The content scrolls
 * when it does not fit. See APP.md section 11.
 *
 * The buttons lie where "Play" was, so a press that begins before the double tap timeout has passed
 * since the picker appeared never clicks, also when it ends later: the second tap of a double tap on
 * "Play" does nothing.
 *
 * @param onMode gets the mode the player chose.
 * @param onBack leaves the picker without a choice.
 * @param dailyBest the line under "Daily challenge", read while composing; while it is null the line
 *   is empty and keeps its height, so that no button moves when it arrives.
 */
@Composable
internal fun ModePicker(onMode: (GameMode) -> Unit, onBack: () -> Unit, dailyBest: () -> String? = { null }) {
    val takesPresses = rememberTakesPresses()
    Box(
        Modifier
            .fillMaxSize()
            .background(DuskPalette.background)
            .pointerInput(takesPresses) { dropEarlyPresses(takesPresses) }
            .testTag(MODE_PICKER_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Choose a mode", color = DuskPalette.text, fontSize = 28.sp, textAlign = TextAlign.Center)
            MODES.forEach { (mode, label) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(
                        onClick = { onMode(mode) },
                        modifier = Modifier.width(BUTTON_WIDTH),
                        contentPadding = BUTTON_PADDING,
                    ) {
                        Text(label)
                    }
                    if (mode == GameMode.DAILY) DailyBestLine(dailyBest())
                }
            }
            TextButton(onClick = onBack) { Text("Back") }
        }
    }
}

/** A muted line. Empty text is as high as a line of it. */
@Composable
private fun DailyBestLine(text: String?) {
    Text(text.orEmpty(), Modifier.testTag(DAILY_BEST_TAG), color = DuskPalette.textMuted, fontSize = 14.sp)
}

/** False until the double tap timeout has passed since this entered the composition. */
@Composable
private fun rememberTakesPresses(): State<Boolean> {
    val doubleTapMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val takesPresses = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(doubleTapMs)
        takesPresses.value = true
    }
    return takesPresses
}

/**
 * Consumes every press that goes down while [ready] is false, before the buttons see it. A button
 * never starts on a consumed press, so that press cannot click whenever it ends.
 */
private suspend fun PointerInputScope.dropEarlyPresses(ready: State<Boolean>) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (!ready.value) event.changes.filter { it.changedToDownIgnoreConsumed() }.forEach { it.consume() }
        }
    }
}
