package dev.aitris.game

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.Board
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameStatus
import dev.aitris.feedback.DeviceFeedback
import dev.aitris.feedback.GameFeedback
import dev.aitris.input.gameGestures
import dev.aitris.ui.theme.LocalPalette
import dev.aitris.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * The game screen in portrait layout. It shows the ghost piece and reads swipes as [settings] say and
 * hands them to the feedback before anything else reaches it. See APP.md sections 6, 8 and 9.
 */
@Composable
fun GameScreen(
    onQuit: () -> Unit,
    viewModel: GameViewModel = viewModel(),
    palette: Palette = LocalPalette.current,
    settings: GameSettings = GameSettings(),
    createFeedback: (View) -> GameFeedback = ::DeviceFeedback,
) {
    // Not read in this body: the snapshot differs in every frame, and the screen must not recompose
    // with it. The well reads it while drawing, the rest reads what is derived from it (APP.md section 4).
    val snapshot = viewModel.state.collectAsStateWithLifecycle()
    val status by remember(snapshot) { derivedStateOf { snapshot.value.status } }
    val topBar = remember(snapshot) { derivedStateOf { snapshot.value.toTopBarState() } }
    val sideScore = remember(snapshot) { derivedStateOf { snapshot.value.toSideScore() } }
    val sideHold = remember(snapshot) { derivedStateOf { snapshot.value.toSideHold() } }
    val sideNext = remember(snapshot) { derivedStateOf { snapshot.value.toNextList() } }
    val mode by remember(snapshot) { derivedStateOf { snapshot.value.mode } }
    val best = viewModel.best.collectAsStateWithLifecycle()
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
    // The status is read from the ViewModel, not from `status`: the collection stops below STARTED,
    // so on the way back that copy can still say PLAYING for a game paused in the meantime, which
    // would start the music and take the audio focus from another app.
    LifecycleResumeEffect(feedback, status) {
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
    BackHandler(enabled = status == GameStatus.PLAYING || countdown.number != null) { pause() }
    // Set by "Restart" and "Play again", whose buttons lie over the board.
    val restarted = remember { mutableStateOf(false) }
    val boardTakesTouches = rememberBoardTakesTouches(status, restarted)
    // The pause and game over screens still take taps while the screen fades out.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val restart = lifecycle.unlessLeft {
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

    val screenOn = if (status == GameStatus.PLAYING) Modifier.keepScreenOn() else Modifier
    // Everything under the header, whichever layout: where the swipes and taps are read.
    val gestures = Modifier
        .testTag(GESTURE_AREA_TAG)
        // Always there, so that every finger that goes down belongs to the area, also
        // while the board is closed. Without it Compose forgets such a finger and can
        // hand its next move to the gestures as a new touch.
        .pointerInput(Unit) {}
        .then(if (status == GameStatus.PLAYING) Modifier.systemGestureExclusion() else Modifier)
        .then(
            if (boardTakesTouches) {
                Modifier.gameGestures(
                    cellWidthPx = { cellPx },
                    onInput = viewModel::onTouchInput,
                    sensitivity = settings.swipeSensitivity,
                    onTouchStart = viewModel::onTouchStart,
                )
            } else {
                Modifier
            },
        )
    val well: @Composable BoxScope.(rows: Int) -> Unit = { rows ->
        Playfield(
            snapshot = { snapshot.value },
            palette = palette,
            showGhost = settings.ghost,
            rows = rows,
            flash = { lineFlash },
            flashAgeMs = { flashAgeMs },
            mode = mode,
            modifier = Modifier
                .aspectRatio(Board.WIDTH.toFloat() / rows, matchHeightConstraintsFirst = true)
                .onSizeChanged { cellPx = it.width / 10f },
        )
        countdown.number?.let { CountdownNumber(it, palette) }
    }
    // A screen reader says the mode once, as this screen appears; the name on the well has no node.
    val spokenMode = mode.name.lowercase().replaceFirstChar(Char::uppercase)
    Box(Modifier.fillMaxSize().then(screenOn).semantics { paneTitle = spokenMode }) {
        if (settings.nextPieces == NextPieces.TOP) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(palette.background)
                    .safeDrawingPadding()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LiveTopBar(
                    state = topBar,
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(TOP_BAR_HEIGHT)
                        .testTag("topBar"),
                    elapsedMs = { snapshot.value.elapsedMs },
                    onPause = pause,
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(gestures),
                    contentAlignment = Alignment.Center,
                ) {
                    well(Board.VISIBLE_HEIGHT)
                }
            }
        } else {
            SideLayout(
                columnOnTheLeft = settings.nextPieces == NextPieces.LEFT,
                palette = palette,
                game = SideGame(
                    mode = mode,
                    goal = viewModel.goal,
                    score = sideScore,
                    hold = sideHold,
                    next = sideNext,
                    best = best,
                    elapsedMs = { snapshot.value.elapsedMs },
                ),
                onPause = pause,
                modifier = gestures,
                well = well,
            )
        }

        if (status == GameStatus.PAUSED && countdown.number == null) {
            PauseOverlay(
                palette = palette,
                onResume = lifecycle.unlessLeft(countdown::start),
                onRestart = restart,
                onQuit = onQuit,
            )
        }

        if (status == GameStatus.GAME_OVER) {
            // A finished game publishes no new snapshots, so reading it here costs nothing.
            GameOverOverlay(snapshot.value, summary, palette, onPlayAgain = restart, onMenu = onQuit)
        }
    }
}

/**
 * Wraps the action of a pause or game over button so that it does nothing once the screen is being
 * left. The back stack entry drops below STARTED as soon as it is popped, but the screen stays on top
 * while it fades out, and "Restart" would then give up the game that "Quit to menu" has just kept.
 * Not `whenResumed` as for navigation: a screen that is still fading in is not RESUMED, and its
 * "Resume" must work.
 */
private fun Lifecycle.unlessLeft(action: () -> Unit): () -> Unit = {
    if (currentState.isAtLeast(Lifecycle.State.STARTED)) action()
}

/**
 * The top bar with its state read here and not in the screen: a soft drop changes the score in every
 * row, and only the bar has to recompose for it.
 */
@Composable
private fun LiveTopBar(
    state: State<TopBarState>,
    palette: Palette,
    modifier: Modifier,
    elapsedMs: () -> Long,
    onPause: () -> Unit,
) {
    TopBar(state.value, palette, modifier, elapsedMs, onPause)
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

/** Test tag of the gesture area: everything under the top bar, with the well centered in it. */
internal const val GESTURE_AREA_TAG = "gestureArea"
