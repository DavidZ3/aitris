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
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** How often the parts of the game screen with the pieces beside the board recompose. */
@OptIn(InternalComposeTracingApi::class)
@RunWith(AndroidJUnit4::class)
class SideRecompositionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val runs = RunCounter()
    private var viewModel by mutableStateOf(newViewModel(GameMode.MARATHON))

    @Before
    fun openGame() {
        composeRule.mainClock.autoAdvance = false
        Composer.setTracer(runs)
        composeRule.setContent {
            GameScreen(
                onQuit = {},
                viewModel = viewModel,
                settings = GameSettings(nextPieces = NextPieces.RIGHT),
                createFeedback = { RecordingFeedback() },
            )
        }
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.runOnUiThread { viewModel.restart() }
        advance()
        assertEquals(GameStatus.PLAYING, state().status)
        // The counter sees every part, so a count of zero later means that it did not run.
        for (name in PARTS) assertTrue("$name was never counted", runs.of(name) > 0)
    }

    @After
    fun stopCounting() {
        Composer.setTracer(NoTracer)
    }

    @Test
    fun aFallingPieceRecomposesNoPart() {
        val before = state()
        runs.clear()

        fall(FRAMES)

        assertEquals("no lock", before.stats.pieces, state().stats.pieces)
        assertTrue("the piece did not fall", checkNotNull(state().active).y < checkNotNull(before.active).y)
        for (name in PARTS) assertRanAtMost(name, 0)
    }

    @Test
    fun aSoftDropRecomposesTheScoreAndNothingBesideTheBoard() {
        val before = state()
        runs.clear()

        composeRule.runOnUiThread { viewModel.onInput(Input.SoftDropPressed) }
        fall(SOFT_DROP_FRAMES)

        assertTrue("the score did not rise", state().score > before.score)
        assertTrue("the header did not follow", runs.of(MAIN_NUMBER) > 1)
        for (name in listOf(SCREEN, LAYOUT, HOLD, NEXT, NUMBERS, RING)) assertRanAtMost(name, 0)
    }

    @Test
    fun aNewPieceComposesTheNextPiecesOnceAndNotTheHold() {
        val before = state().next
        runs.clear()

        composeRule.runOnUiThread { viewModel.onInput(Input.HardDrop) }
        advance()

        assertNotEquals(before, state().next)
        assertEquals(1, runs.of(NEXT))
        // A hold cannot be used again until the next piece locks, so a lock changes nothing there.
        assertRanAtMost(HOLD, 0)
        assertRanAtMost(SCREEN, 0)
    }

    @Test
    fun aHoldComposesTheHoldBoxOnce() {
        runs.clear()

        composeRule.runOnUiThread { viewModel.onInput(Input.Hold) }
        advance()

        assertEquals(1, runs.of(HOLD))
    }

    @Test
    fun aRunningSprintRecomposesTheTimeAlone() {
        val sprint = newViewModel(GameMode.SPRINT)
        composeRule.runOnUiThread { viewModel = sprint }
        advance()
        assertEquals(GameMode.SPRINT, state().mode)
        runs.clear()

        fall(FRAMES)

        assertTrue("the time ran ${runs.of(TIME)} times", runs.of(TIME) in TIME_RUNS)
        for (name in PARTS) assertRanAtMost(name, 0)
    }

    private fun newViewModel(mode: GameMode) =
        GameViewModel(configFactory = { GameConfig(seed = 1L, startLevel = START_LEVEL, mode = mode) })

    private fun fall(frames: Int) {
        repeat(frames) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }
    }

    private fun advance() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    private fun assertRanAtMost(name: String, max: Int) {
        assertTrue("$name ran ${runs.of(name)} times", runs.of(name) <= max)
    }

    private fun state(): GameSnapshot = composeRule.runOnUiThread { viewModel.state.value }

    private companion object {
        const val SCREEN = "dev.aitris.game.GameScreen"
        const val LAYOUT = "dev.aitris.game.SideLayout"
        const val MAIN_NUMBER = "dev.aitris.game.MainNumber"
        const val NUMBERS = "dev.aitris.game.SideNumberPanel"
        const val RING = "dev.aitris.game.ProgressRing"
        const val HOLD = "dev.aitris.game.HoldPanel"
        const val NEXT = "dev.aitris.game.NextColumn"
        const val TIME = "dev.aitris.game.RunningTime"
        val PARTS = listOf(SCREEN, LAYOUT, MAIN_NUMBER, NUMBERS, RING, HOLD, NEXT)

        /** [FRAMES] frames are about a second: at most ten new tenths, and one for the boundary. */
        val TIME_RUNS = 5..11

        /** At this level a row takes about 355 ms, so the piece falls within [FRAMES] frames. */
        const val START_LEVEL = 5
        const val FRAMES = 60
        const val SOFT_DROP_FRAMES = 15
        const val SETTLE_MS = 100L
    }
}
