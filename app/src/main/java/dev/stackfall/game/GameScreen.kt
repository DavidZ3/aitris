package dev.stackfall.game

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.feedback.DeviceFeedback
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.input.gameGestures
import dev.stackfall.ui.theme.DuskPalette
import dev.stackfall.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * The game screen in portrait layout. It shows the ghost piece and reads swipes as [settings] say and
 * hands them to the feedback before anything else reaches it. See APP.md sections 6, 8 and 9.
 */
@Composable
fun GameScreen(
    onQuit: () -> Unit,
    viewModel: GameViewModel = viewModel(),
    palette: Palette = DuskPalette,
    settings: GameSettings = GameSettings(),
    createFeedback: (View) -> GameFeedback = ::DeviceFeedback,
) {
    val snapshot by viewModel.state.collectAsStateWithLifecycle()
    val summary by viewModel.gameOverSummary.collectAsStateWithLifecycle()
    var cellPx by remember { mutableFloatStateOf(0f) }
    var lineFlash by remember { mutableStateOf<LineFlash?>(null) }
    var flashAgeMs by remember { mutableFloatStateOf(0f) }
    val view = LocalView.current
    val feedback = remember(view) { createFeedback(view) }
    val currentFeedback by rememberUpdatedState(feedback)

    DisposableEffect(feedback) {
        onDispose { feedback.release() }
    }

    // Ahead of the lifecycle effect below: effects run in this order, so the feedback knows the
    // settings before its first update and event, and music that is off never asks for the focus.
    DisposableEffect(feedback, settings) {
        feedback.apply(settings)
        onDispose {}
    }

    // A lifecycle effect, not a composition keyed on the lifecycle state: it pauses the music inside
    // ON_PAUSE, while an app going to the background may never get another frame to recompose in.
    // The status is read from the ViewModel, not from `snapshot`: the collection stops below STARTED,
    // so on the way back that copy can still say PLAYING for a game paused in the meantime, which
    // would start the music and take the audio focus from another app.
    LifecycleResumeEffect(feedback, snapshot.status) {
        feedback.update(viewModel.state.value.status, resumed = true)
        onPauseOrDispose { feedback.update(viewModel.state.value.status, resumed = false) }
    }

    val countdown = rememberResumeCountdown(onDone = viewModel::resume)
    // Also ends a countdown: the game is still paused then, and must stay so.
    val pause = {
        countdown.cancel()
        viewModel.pause()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { pause() }
    // A screen that is still opening has not resumed, so it gets no ON_PAUSE, only ON_STOP.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { pause() }
    BackHandler(enabled = snapshot.status == GameStatus.PLAYING || countdown.number != null) { pause() }
    // Set by "Restart" and "Play again", whose buttons lie over the board.
    val restarted = remember { mutableStateOf(false) }
    val boardTakesTouches = rememberBoardTakesTouches(snapshot.status, restarted)
    val restart = {
        countdown.cancel()
        restarted.value = true
        viewModel.restart()
    }

    HideSystemBars()

    LaunchedEffect(viewModel) {
        viewModel.start()
        viewModel.runFrameLoop()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (event is GameEvent.LinesCleared) {
                lineFlash = lineFlashFor(event.rows)
                flashAgeMs = 0f
            }
            currentFeedback.onEvent(event)
        }
    }

    // The flash ages on the frame clock, not with new snapshots, so it also fades once the game stops.
    LaunchedEffect(lineFlash) {
        if (lineFlash == null) return@LaunchedEffect
        val startNanos = withFrameNanos { it }
        do {
            flashAgeMs = (withFrameNanos { it } - startNanos) / NANOS_PER_MS
        } while (flashAgeMs < FLASH_MS)
        lineFlash = null
    }

    val screenOn = if (snapshot.status == GameStatus.PLAYING) Modifier.keepScreenOn() else Modifier
    Box(Modifier.fillMaxSize().then(screenOn)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(palette.background)
                .safeDrawingPadding()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TopBar(
                snapshot = snapshot,
                palette = palette,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(TOP_BAR_HEIGHT)
                    .testTag("topBar"),
                onPause = pause,
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(GESTURE_AREA_TAG)
                    // Always there, so that every finger that goes down belongs to the area, also
                    // while the board is closed. Without it Compose forgets such a finger and can
                    // hand its next move to the gestures as a new touch.
                    .pointerInput(Unit) {}
                    .then(if (snapshot.status == GameStatus.PLAYING) Modifier.systemGestureExclusion() else Modifier)
                    .then(
                        if (boardTakesTouches) {
                            Modifier.gameGestures({ cellPx }, viewModel::onInput, settings.swipeSensitivity)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Playfield(
                    snapshot = { snapshot },
                    palette = palette,
                    showGhost = settings.ghost,
                    flash = { lineFlash },
                    flashAgeMs = { flashAgeMs },
                    modifier = Modifier
                        .aspectRatio(0.5f, matchHeightConstraintsFirst = true)
                        .onSizeChanged { cellPx = it.width / 10f },
                )
                countdown.number?.let { CountdownNumber(it, palette) }
            }
        }

        if (snapshot.status == GameStatus.PAUSED && countdown.number == null) {
            PauseOverlay(
                palette = palette,
                onResume = countdown::start,
                onRestart = restart,
                onQuit = onQuit,
            )
        }

        if (snapshot.status == GameStatus.GAME_OVER) {
            GameOverOverlay(snapshot, summary, palette, onPlayAgain = restart, onMenu = onQuit)
        }
    }
}

/** HOLD on the left, the HUD in the middle, then the next pieces and the pause button. */
@Composable
internal fun TopBar(
    snapshot: GameSnapshot,
    palette: Palette,
    modifier: Modifier = Modifier,
    onPause: () -> Unit = {},
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.width(HOLD_WIDTH), horizontalAlignment = Alignment.CenterHorizontally) {
            TopBarLabel("HOLD", palette)
            PiecePreview(
                type = snapshot.hold,
                palette = palette,
                dimmed = !snapshot.holdAvailable,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .testTag("holdPreview"),
            )
        }
        Hud(
            score = snapshot.score,
            level = snapshot.level,
            lines = snapshot.lines,
            palette = palette,
            modifier = Modifier.weight(1f),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            TopBarLabel("NEXT", palette)
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                NEXT_PREVIEW_SIZES.forEachIndexed { index, size ->
                    PiecePreview(
                        type = snapshot.next.getOrNull(index),
                        palette = palette,
                        dimmed = false,
                        modifier = Modifier
                            .size(size)
                            .testTag("next$index"),
                    )
                }
            }
        }
        PauseButton(palette, onPause)
    }
}

/** The pause button at the end of the top bar. */
@Composable
private fun PauseButton(palette: Palette, onPause: () -> Unit) {
    Box(
        Modifier
            .size(PAUSE_BUTTON_SIZE)
            .testTag("pauseButton")
            .clickable { onPause() }
            .semantics { contentDescription = "Pause" },
        contentAlignment = Alignment.Center,
    ) {
        Text("II", color = palette.text, fontSize = 18.sp)
    }
}

/**
 * Whether the board takes touches: only while the game is PLAYING. Turning this off ends a gesture
 * in progress, and a finger that is already down when it opens again is not picked up. After
 * "Restart" and "Play again" ([restarted]) the board stays closed for the time of a double tap, so
 * the second tap does not rotate the new piece. A resume needs no such delay: the countdown is
 * longer than a double tap, and the first touch after "1" counts.
 */
@Composable
private fun rememberBoardTakesTouches(status: GameStatus, restarted: MutableState<Boolean>): Boolean {
    val doubleTapMs = LocalViewConfiguration.current.doubleTapTimeoutMillis
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(status) {
        open = false
        if (status == GameStatus.PLAYING) {
            if (restarted.value) delay(doubleTapMs)
            open = true
        }
        restarted.value = false
    }
    return open && status == GameStatus.PLAYING
}

/** A 10.sp label with a tight line, so a 44.dp preview still fits under it in the top bar. */
@Composable
private fun TopBarLabel(text: String, palette: Palette) {
    Text(text, color = palette.textMuted, fontSize = 10.sp, lineHeight = 14.sp)
}

private val TOP_BAR_HEIGHT = 60.dp
private val HOLD_WIDTH = 44.dp
private val PAUSE_BUTTON_SIZE = 40.dp

/** Edge lengths of the next previews: the piece that spawns next is the largest. */
private val NEXT_PREVIEW_SIZES = listOf(44.dp, 30.dp, 30.dp)

/** Test tag of the gesture area: everything under the top bar, with the well centered in it. */
internal const val GESTURE_AREA_TAG = "gestureArea"
