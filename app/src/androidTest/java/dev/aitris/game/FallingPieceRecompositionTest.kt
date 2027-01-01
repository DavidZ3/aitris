package dev.aitris.game

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.RecordingFeedback
import dev.aitris.awaitFullScreen
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * While a piece only falls, nothing of the game screen recomposes, in any place of the next pieces and
 * any mode, but the running time of a mode with a goal.
 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(AndroidJUnit4::class)
class FallingPieceRecompositionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val runs = RunCounter()
    private var viewModel by mutableStateOf(newViewModel(GameMode.MARATHON))
    private var place by mutableStateOf(NextPieces.TOP)

    @After
    fun stopCounting() {
        Composer.setTracer(NoTracer)
    }

    @Test
    fun onlyTheRunningTimeRecomposes() {
        composeRule.mainClock.autoAdvance = false
        Composer.setTracer(runs)
        composeRule.setContent {
            GameScreen(
                onQuit = {},
                viewModel = viewModel,
                settings = GameSettings(nextPieces = place),
                createFeedback = { RecordingFeedback() },
            )
        }
        composeRule.awaitFullScreen(composeRule.activity)

        val wrong = mutableListOf<String>()
        for (side in NextPieces.entries) {
            for (mode in GameMode.entries) {
                composeRule.runOnUiThread {
                    place = side
                    viewModel = newViewModel(mode)
                }
                advance()
                val before = state()
                runs.clear()

                repeat(FRAMES) {
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.waitForIdle()
                }

                val after = state()
                assertEquals("$side $mode: a lock", before.stats.pieces, after.stats.pieces)
                assertTrue("$side $mode: no fall", checkNotNull(after.active).y < checkNotNull(before.active).y)
                val timed = mode == GameMode.SPRINT || mode == GameMode.CHEESE
                val ran = runs.ofTheApp()
                val others = ran.filterKeys { !(timed && it in TIME_PARTS) }
                if (others.isNotEmpty()) wrong += "$side $mode: $others"
                if (timed && ran.filterKeys { it in TIME_PARTS }.values.none { it in TIME_RUNS }) {
                    wrong += "$side $mode: the time ran $ran"
                }
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    private fun newViewModel(mode: GameMode) =
        GameViewModel(configFactory = { GameConfig(seed = 1L, startLevel = START_LEVEL, mode = mode) })

    private fun advance() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    private fun state(): GameSnapshot = composeRule.runOnUiThread { viewModel.state.value }

    private companion object {
        /** The composables that show the time: with the pieces beside the board and in the top bar. */
        val TIME_PARTS = setOf(
            "dev.aitris.game.RunningTime",
            "dev.aitris.game.SideNumberText",
            "dev.aitris.game.TimeNumber",
            "dev.aitris.game.HudNumber",
        )
        val TIME_RUNS = 5..11
        const val START_LEVEL = 5
        const val FRAMES = 60
        const val SETTLE_MS = 100L
    }
}
