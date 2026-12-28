package dev.stackfall.game

import android.view.View
import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.feedback.DeviceFeedback
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.input.gameGestures
import dev.stackfall.ui.theme.DuskPalette
import dev.stackfall.ui.theme.Palette

/** The game screen in portrait layout. See APP.md section 6. */
@Composable
fun GameScreen(
    onQuit: () -> Unit,
    viewModel: GameViewModel = viewModel(),
    palette: Palette = DuskPalette,
    createFeedback: (View) -> GameFeedback = ::DeviceFeedback,
) {
    val snapshot by viewModel.state.collectAsStateWithLifecycle()
    var cellPx by remember { mutableFloatStateOf(0f) }
    var lineFlash by remember { mutableStateOf<LineFlash?>(null) }
    val view = LocalView.current
    val feedback = remember(view) { createFeedback(view) }
    val currentFeedback by rememberUpdatedState(feedback)

    DisposableEffect(feedback) {
        onDispose { feedback.release() }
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

    HideSystemBars()

    LaunchedEffect(viewModel) {
        viewModel.start()
        viewModel.runFrameLoop()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (event is GameEvent.LinesCleared) {
                lineFlash = lineFlashFor(event.rows, System.nanoTime())
            }
            currentFeedback.onEvent(event)
        }
    }

    Box(Modifier.fillMaxSize()) {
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
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(GESTURE_AREA_TAG)
                    .systemGestureExclusion()
                    .gameGestures(cellPx, viewModel::onInput),
                contentAlignment = Alignment.Center,
            ) {
                Playfield(
                    snapshot = { snapshot },
                    palette = palette,
                    flash = { lineFlash },
                    modifier = Modifier
                        .aspectRatio(0.5f, matchHeightConstraintsFirst = true)
                        .onSizeChanged { cellPx = it.width / 10f },
                )
            }
        }

        if (snapshot.status == GameStatus.GAME_OVER) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(palette.background.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Game over", color = palette.text, fontSize = 28.sp)
                    Button(onClick = { viewModel.restart() }) { Text("Play again") }
                }
            }
        }
    }
}

/** HOLD on the left, the HUD in the middle and the next pieces on the right. */
@Composable
internal fun TopBar(snapshot: GameSnapshot, palette: Palette, modifier: Modifier = Modifier) {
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
    }
}

/** A 10.sp label with a tight line, so a 44.dp preview still fits under it in the top bar. */
@Composable
private fun TopBarLabel(text: String, palette: Palette) {
    Text(text, color = palette.textMuted, fontSize = 10.sp, lineHeight = 14.sp)
}

private val TOP_BAR_HEIGHT = 60.dp
private val HOLD_WIDTH = 44.dp

/** Edge lengths of the next previews: the piece that spawns next is the largest. */
private val NEXT_PREVIEW_SIZES = listOf(44.dp, 30.dp, 30.dp)

/** Test tag of the gesture area: everything under the top bar, with the well centered in it. */
internal const val GESTURE_AREA_TAG = "gestureArea"
