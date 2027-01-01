package dev.aitris.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aitris.data.START_LEVELS
import dev.aitris.engine.GameMode
import dev.aitris.ui.theme.LocalPalette
import kotlinx.coroutines.delay

/** Test tag of the mode picker. */
internal const val MODE_PICKER_TAG = "modePicker"

/** Test tag of the frame around the level and the modes it applies to. */
internal const val LEVEL_GROUP_TAG = "levelGroup"

/** The modes that start at the chosen level, top to bottom, with their button labels. */
private val LEVEL_MODES = listOf(GameMode.MARATHON to "Marathon", GameMode.ZEN to "Zen")

/** The modes that always start at level 1, below those. */
private val OTHER_MODES = listOf(GameMode.SPRINT to "Sprint 40", GameMode.CHEESE to "Cheese 100")

private val BUTTON_WIDTH = 240.dp
private val STEP_SIZE = 56.dp
private val GROUP_SHAPE = RoundedCornerShape(28.dp)

/** Narrower sides than a button's default, so that the longest label stays on one line with large fonts. */
private val BUTTON_PADDING = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

/**
 * Covers the menu and asks for the mode of a new game: one button per mode, then "Back". The modes
 * that start at the chosen level stand in a frame with the choice of it, above the others. The cover is
 * opaque, so nothing of the menu shows, and touches beside the buttons stop here. The content scrolls
 * when it does not fit. See APP.md section 11.
 *
 * The buttons lie where "Play" was, so a press that begins before the double tap timeout has passed
 * since the picker appeared never clicks, also when it ends later: the second tap of a double tap on
 * "Play" does nothing.
 *
 * @param startLevel the chosen level, or null while it is not known yet.
 * @param onStartLevel gets the level the player changed it to, one of [START_LEVELS].
 * @param onMode gets the mode the player chose.
 * @param onBack leaves the picker without a choice.
 */
@Composable
internal fun ModePicker(
    startLevel: Int?,
    onStartLevel: (Int) -> Unit,
    onMode: (GameMode) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    val takesPresses = rememberTakesPresses()
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .pointerInput(takesPresses) { dropEarlyPresses(takesPresses) }
            .testTag(MODE_PICKER_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Choose a mode", color = palette.text, fontSize = 28.sp, textAlign = TextAlign.Center)
            LevelGroup {
                LevelStepper(startLevel, onStartLevel)
                ModeButtons(LEVEL_MODES, onMode)
            }
            ModeButtons(OTHER_MODES, onMode)
            TextButton(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun ModeButtons(modes: List<Pair<GameMode, String>>, onMode: (GameMode) -> Unit) {
    modes.forEach { (mode, label) ->
        Button(
            onClick = { onMode(mode) },
            modifier = Modifier.width(BUTTON_WIDTH),
            contentPadding = BUTTON_PADDING,
        ) {
            Text(label)
        }
    }
}

/** The frame that shows what the level belongs to. */
@Composable
private fun LevelGroup(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier
            .testTag(LEVEL_GROUP_TAG)
            .background(palette.wellBackground, GROUP_SHAPE)
            .border(1.dp, palette.wellBorder, GROUP_SHAPE)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/**
 * Minus, the level under its name, and plus, as wide as a mode button. The number has the room
 * between the two buttons, so nothing moves when it gets a second digit.
 */
@Composable
private fun LevelStepper(level: Int?, onLevel: (Int) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.width(BUTTON_WIDTH), verticalAlignment = Alignment.CenterVertically) {
        StepButton("\u2212", "Lower level", enabled = level != null && level > START_LEVELS.first) {
            level?.let { onLevel(it - 1) }
        }
        val spoken = level?.let { "Starting level $it, for Marathon and Zen" }.orEmpty()
        Column(
            Modifier
                .weight(1f)
                .clearAndSetSemantics {
                    contentDescription = spoken
                    liveRegion = LiveRegionMode.Polite
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Level", color = palette.textMuted, fontSize = 14.sp, lineHeight = 18.sp)
            Text(
                level?.toString().orEmpty(),
                color = palette.text,
                fontSize = 28.sp,
                lineHeight = 32.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        StepButton("+", "Raise level", enabled = level != null && level < START_LEVELS.last) {
            level?.let { onLevel(it + 1) }
        }
    }
}

/** A round button with [sign], which screen readers call [description]. */
@Composable
private fun StepButton(sign: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(STEP_SIZE)
            .semantics { contentDescription = description },
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(sign, Modifier.clearAndSetSemantics {}, fontSize = 24.sp)
    }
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
