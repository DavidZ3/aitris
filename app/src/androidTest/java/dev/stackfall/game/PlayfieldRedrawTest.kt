package dev.stackfall.game

import android.view.Choreographer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.Input
import dev.stackfall.ui.theme.DuskPalette
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * When the well draws: only when its picture changes (APP.md section 4). The `flash` lambda is read
 * once by every run of the draw lambda, so it counts the draws. The well has its own layer here, so
 * that nothing else on the screen makes it draw. The test sends the game its frames itself.
 */
@RunWith(AndroidJUnit4::class)
class PlayfieldRedrawTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 42L) })

    @Volatile
    private var draws = 0
    private var nanos = 0L

    @Before
    fun openWell() {
        composeRule.setContent {
            val snapshot by viewModel.state.collectAsState()
            Playfield(
                snapshot = { snapshot },
                palette = DuskPalette,
                modifier = Modifier
                    .size(200.dp, 400.dp)
                    .graphicsLayer(),
                flash = {
                    draws++
                    null
                },
                flashAgeMs = { 0f },
            )
        }
        composeRule.runOnUiThread {
            viewModel.start()
            viewModel.advanceFrame(nanos)
        }
        settle()
        assertTrue("the well was never drawn", draws > 0)
    }

    @Test
    fun framesThatChangeNothingVisibleDrawTheWellAtMostTwice() {
        val before = state()
        val drawsBefore = draws

        repeat(FRAMES) {
            frame(QUIET_FRAME_MS)
            settle()
        }

        val after = state()
        assertEquals(before.elapsedMs + FRAMES * QUIET_FRAME_MS, after.elapsedMs)
        assertEquals(before.toWellState(), after.toWellState())
        val count = draws - drawsBefore
        assertTrue("the well drew $count times in $FRAMES frames", count <= 2)
    }

    @Test
    fun aMoveDrawsTheWell() {
        val before = state()

        assertDraws("a move") {
            viewModel.onInput(Input.MoveLeftPressed)
            viewModel.onInput(Input.MoveLeftReleased)
            sendFrame(QUIET_FRAME_MS)
        }

        assertEquals(checkNotNull(before.active).x - 1, checkNotNull(state().active).x)
    }

    @Test
    fun aFallByOneRowDrawsTheWell() {
        val before = state()

        // Level 1 falls one row per second.
        assertDraws("a fall") { repeat(FALL_FRAMES) { sendFrame(LONGEST_FRAME_MS) } }

        assertEquals(checkNotNull(before.active).y - 1, checkNotNull(state().active).y)
        assertEquals(before.board, state().board)
    }

    @Test
    fun aLockDrawsTheWell() {
        val before = state()

        assertDraws("a lock") {
            viewModel.onInput(Input.HardDrop)
            sendFrame(QUIET_FRAME_MS)
        }

        assertEquals(before.stats.pieces + 1, state().stats.pieces)
    }

    @Test
    fun aClearedLineDrawsTheWell() {
        // Seed 42: the first three pieces and the fourth, moved like this, fill the bottom row.
        composeRule.runOnUiThread {
            drop(left = 5)
            drop()
            drop(right = 3)
        }
        settle()
        assertEquals(0, state().lines)
        var cleared = false

        assertDraws("a cleared line") {
            drop(rotations = 3, right = 5)
            cleared = state().lines == 1
        }

        assertTrue("the script cleared no line", cleared)
    }

    private fun drop(left: Int = 0, right: Int = 0, rotations: Int = 0) {
        repeat(rotations) { viewModel.onInput(Input.RotateCw) }
        repeat(left) {
            viewModel.onInput(Input.MoveLeftPressed)
            viewModel.onInput(Input.MoveLeftReleased)
        }
        repeat(right) {
            viewModel.onInput(Input.MoveRightPressed)
            viewModel.onInput(Input.MoveRightReleased)
        }
        viewModel.onInput(Input.HardDrop)
        sendFrame(QUIET_FRAME_MS)
    }

    /** Runs [change] on the UI thread and waits for the draw that must follow it. */
    private fun assertDraws(what: String, change: () -> Unit) {
        settle()
        val before = draws
        composeRule.runOnUiThread { change() }
        composeRule.waitUntil("$what draws the well", DRAW_TIMEOUT_MS) { draws > before }
    }

    private fun frame(millis: Long) = composeRule.runOnUiThread { sendFrame(millis) }

    private fun sendFrame(millis: Long) {
        nanos += millis * NANOS_PER_MILLI
        viewModel.advanceFrame(nanos)
    }

    /** Waits until a change made before the call has been drawn: two display frames after idle. */
    private fun settle() {
        composeRule.waitForIdle()
        val drawn = CountDownLatch(1)
        composeRule.runOnUiThread {
            val choreographer = Choreographer.getInstance()
            choreographer.postFrameCallback { choreographer.postFrameCallback { drawn.countDown() } }
        }
        assertTrue("no display frame", drawn.await(DRAW_TIMEOUT_MS, TimeUnit.MILLISECONDS))
    }

    private fun state(): GameSnapshot = viewModel.state.value

    private companion object {
        const val FRAMES = 60
        const val QUIET_FRAME_MS = 10L
        const val LONGEST_FRAME_MS = 100L
        const val FALL_FRAMES = 10
        const val NANOS_PER_MILLI = 1_000_000L
        const val DRAW_TIMEOUT_MS = 5_000L
    }
}
