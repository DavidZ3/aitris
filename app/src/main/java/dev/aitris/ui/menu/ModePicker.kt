package dev.aitris.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isOutOfBounds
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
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
 * @param onStartLevel gets each level the player changes it to, one of [START_LEVELS]. Holding minus or
 *   plus changes it again and again.
 * @param onMode gets the mode the player chose.
 * @param onBack leaves the picker without a choice.
 * @param onSaveLevel gets the level to keep: once after a tap, and once when a hold has ended.
 */
@Composable
internal fun ModePicker(
    startLevel: Int?,
    onStartLevel: (Int) -> Unit,
    onMode: (GameMode) -> Unit,
    onBack: () -> Unit,
    onSaveLevel: (Int) -> Unit,
) {
    val palette = LocalPalette.current
    val takesPresses = rememberTakesPresses()
    val steps = rememberLevelSteps(startLevel, onStartLevel, onSaveLevel)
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
                LevelStepper(startLevel, steps)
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
private fun LevelStepper(level: Int?, steps: LevelSteps) {
    val palette = LocalPalette.current
    Row(Modifier.width(BUTTON_WIDTH), verticalAlignment = Alignment.CenterVertically) {
        StepButton("\u2212", "Lower level", enabled = level != null && level > START_LEVELS.first, steps, by = -1)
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
        StepButton("+", "Raise level", enabled = level != null && level < START_LEVELS.last, steps, by = 1)
    }
}

/** A round button with [sign], which screen readers call [description]. It steps [by] on a tap or a hold. */
@Composable
private fun StepButton(sign: String, description: String, enabled: Boolean, steps: LevelSteps, by: Int) {
    Button(
        onClick = {
            steps.step(by)
            steps.save()
        },
        enabled = enabled,
        modifier = Modifier
            .size(STEP_SIZE)
            .pointerInput(steps, by) { repeatWhileHeld(steps, by) }
            .semantics { contentDescription = description },
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(sign, Modifier.clearAndSetSemantics {}, fontSize = 24.sp)
    }
}

/** How long a finger stays on a step button before the level starts to repeat. */
private const val HOLD_DELAY_MS = 400L

/** The time from one repeat to the next. */
private const val HOLD_REPEAT_MS = 100L

/**
 * The level steps of both buttons. A step is shown at once and saved when what made it has ended: a
 * tap, or a hold. Nothing steps while the picker is not resumed.
 */
private class LevelSteps(
    private val level: State<Int?>,
    private val lifecycle: Lifecycle,
    private val onLevel: State<(Int) -> Unit>,
    private val onSave: State<(Int) -> Unit>,
) {
    /** How often the app has left the foreground. A hold from before the last time is over. */
    var interruptions = 0
        private set
    private var unsaved: Int? = null

    /** Whether the level can move [by] one: not past a limit, and only while resumed. */
    fun canStep(by: Int): Boolean = level.value?.plus(by)?.let { it in START_LEVELS } == true &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    /** Moves the level [by] one. False if it cannot, see [canStep]. */
    fun step(by: Int): Boolean {
        if (!canStep(by)) return false
        val next = checkNotNull(level.value) + by
        unsaved = next
        onLevel.value(next)
        return true
    }

    /** Saves the level of the last step, if that has not been done. */
    fun save() {
        unsaved?.let { onSave.value(it) }
        unsaved = null
    }

    /** Ends every hold for good and saves. */
    fun interrupt() {
        interruptions++
        save()
    }
}

/** The [LevelSteps] of this picker. They are saved also when the foreground is left. */
@Composable
private fun rememberLevelSteps(level: Int?, onLevel: (Int) -> Unit, onSave: (Int) -> Unit): LevelSteps {
    val currentLevel = rememberUpdatedState(level)
    val currentOnLevel = rememberUpdatedState(onLevel)
    val currentOnSave = rememberUpdatedState(onSave)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val steps = remember(lifecycle) { LevelSteps(currentLevel, lifecycle, currentOnLevel, currentOnSave) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { steps.interrupt() }
    return steps
}

/**
 * Steps [by] after [HOLD_DELAY_MS] of a press and then every [HOLD_REPEAT_MS], until the finger lifts,
 * leaves the button or becomes a scroll. After a repeat or a pause the lift is consumed, so that the button
 * does not click. A press that something else has consumed, as [dropEarlyPresses] does, is not one, and
 * neither is a press on a button that cannot step.
 */
private suspend fun PointerInputScope.repeatWhileHeld(steps: LevelSteps, by: Int) {
    awaitEachGesture {
        val down = awaitFirstDown(pass = PointerEventPass.Initial)
        // A press on a disabled button stays without effect, also when the button is enabled during it:
        // it does not repeat, and its lift is consumed so that it does not click either.
        if (!steps.canStep(by)) {
            awaitEndOfPress(down.id) { true }
            return@awaitEachGesture
        }
        val interruptions = steps.interruptions
        var repeated = false
        // After a repeat, or after the app was away, the lift must not count as a tap.
        val consumesLift = { repeated || steps.interruptions != interruptions }
        var wait = HOLD_DELAY_MS
        try {
            while (withTimeoutOrNull(wait) { awaitEndOfPress(down.id, consumesLift) } == null) {
                if (steps.interruptions != interruptions || !steps.step(by)) {
                    if (repeated) steps.save()
                    awaitEndOfPress(down.id, consumesLift)
                    break
                }
                repeated = true
                wait = HOLD_REPEAT_MS
            }
        } finally {
            // A press that never repeated has nothing of its own to save: a tap saves in onClick.
            if (repeated) steps.save()
        }
    }
}

/** Returns when the press of [id] is over: lifted, moved off the button or taken by a scroll. */
private suspend fun AwaitPointerEventScope.awaitEndOfPress(id: PointerId, consumesLift: () -> Boolean) {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == id } ?: return
        if (change.changedToUpIgnoreConsumed()) {
            if (consumesLift()) change.consume()
            return
        }
        // A scroll takes a move in the main pass, so it shows in the final one.
        val after = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == id } ?: return
        if (after.isConsumed || after.isOutOfBounds(size, extendedTouchPadding)) return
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
