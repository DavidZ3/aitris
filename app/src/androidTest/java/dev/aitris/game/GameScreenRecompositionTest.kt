package dev.aitris.game

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.PLAYFIELD_TAG
import dev.aitris.RecordingFeedback
import dev.aitris.advanceFramesUntil
import dev.aitris.awaitFullScreen
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How often the game screen recomposes, and that what it shows still follows the game. The frame
 * clock is manual, so the game falls by exactly the frames a test advances.
 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(AndroidJUnit4::class)
class GameScreenRecompositionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val runs = RunCounter()
    private var viewModel by mutableStateOf(newViewModel())

    @Before
    fun openGame() {
        composeRule.mainClock.autoAdvance = false
        Composer.setTracer(runs)
        composeRule.setContent {
            GameScreen(onQuit = {}, viewModel = viewModel, createFeedback = { RecordingFeedback() })
        }
        // The bars hide after the window has focus, which resizes the screen.
        composeRule.awaitFullScreen(composeRule.activity)
        // The wait took an unknown number of frames, so every test begins with a fresh game.
        composeRule.runOnUiThread { viewModel.restart() }
        advance(SETTLE_MS)
        assertEquals(GameStatus.PLAYING, state().status)
        // The counter sees both, so a count of zero later means that they did not run.
        assertTrue("GameScreen was never counted", runs.of(SCREEN) > 0)
        assertTrue("TopBar was never counted", runs.of(TOP_BAR) > 0)
        assertTrue("Playfield was never counted", runs.of(PLAYFIELD) > 0)
        assertTrue("NextColumn was never counted", runs.of(COLUMN) > 0)
        assertTrue("LiveNextColumn was never counted", runs.of(LIVE_COLUMN) > 0)
    }

    @After
    fun stopCounting() {
        Composer.setTracer(NoTracer)
    }

    @Test
    fun aFallingPieceRecomposesNeitherTheScreenNorTheTopBarNorTheWell() {
        val before = state()
        runs.clear()

        fall()

        assertFell(before, state())
        assertAtMost(MAX_RUNS, SCREEN)
        assertAtMost(MAX_RUNS, TOP_BAR)
        assertAtMost(MAX_RUNS, PLAYFIELD)
        assertColumnDidNotRun()
    }

    @Test
    fun aHeldSoftDropRecomposesTheTopBarButNotTheScreen() {
        val before = state()
        runs.clear()

        composeRule.runOnUiThread { viewModel.onInput(Input.SoftDropPressed) }
        fall(SOFT_DROP_FRAMES)

        val after = state()
        assertEquals("no lock", before.stats.pieces, after.stats.pieces)
        assertTrue("the score did not rise row by row", after.score - before.score > MAX_RUNS)
        assertTrue("TopBar did not run", runs.of(TOP_BAR) > MAX_RUNS)
        assertAtMost(MAX_RUNS, SCREEN)
        assertAtMost(MAX_RUNS, PLAYFIELD)
        assertColumnDidNotRun()
    }

    /** The time changes ten times a second in a Sprint, and only its number follows it. */
    @Test
    fun aRunningSprintRecomposesTheTimeAndNothingAroundIt() {
        val sprint = openSprint()
        val before = state()
        runs.clear()

        fall()

        assertFell(before, state())
        assertTrue("the time ran ${runs.of(TIME)} times", runs.of(TIME) in TIME_RUNS)
        assertAtMost(MAX_RUNS, SCREEN)
        assertAtMost(MAX_RUNS, TOP_BAR)
        assertAtMost(MAX_RUNS, HUD)
        assertColumnDidNotRun()

        composeRule.runOnUiThread { sprint.pause() }
        advance(SETTLE_MS)
        runs.clear()
        fall()
        assertEquals("the time ran while paused", 0, runs.of(TIME))
    }

    @Test
    fun theTimeStandsStillAfterASprint() {
        val sprint = openSprint()
        composeRule.runOnUiThread { repeat(HARD_DROPS) { sprint.onInput(Input.HardDrop) } }
        composeRule.advanceFramesUntil("game over") { state().status == GameStatus.GAME_OVER }
        advance(SETTLE_MS)
        runs.clear()

        fall()

        assertEquals("the time ran after the game", 0, runs.of(TIME))
    }

    /** The column follows the next pieces, which change when a piece comes. */
    @Test
    fun aNewPieceComposesTheColumnOnce() {
        val before = state().next
        runs.clear()

        composeRule.runOnUiThread { viewModel.onInput(Input.HardDrop) }
        advance(SETTLE_MS)

        assertTrue("the next pieces did not change", state().next != before)
        assertEquals(1, runs.of(COLUMN))
        assertEquals(1, runs.of(LIVE_COLUMN))
    }

    private fun assertColumnDidNotRun() {
        assertEquals("NextColumn ran", 0, runs.of(COLUMN))
        assertEquals("LiveNextColumn ran", 0, runs.of(LIVE_COLUMN))
    }

    private fun openSprint(): GameViewModel {
        val sprint = newViewModel(GameMode.SPRINT)
        composeRule.runOnUiThread { viewModel = sprint }
        advance(SETTLE_MS)
        assertEquals(GameStatus.PLAYING, state().status)
        assertEquals(GameMode.SPRINT, state().mode)
        assertTrue("the time was never counted", runs.of(TIME) > 0)
        return sprint
    }

    @Test
    fun theWellIsDrawnAgainWhileNothingRecomposes() {
        val before = well()
        runs.clear()

        fall()

        assertFalse("the well still shows the old picture", before.contentEquals(well()))
        assertAtMost(MAX_RUNS, SCREEN)
    }

    @Test
    fun aNewScoreAndALockRecomposeTheTopBarAndShowTheScore() {
        runs.clear()

        composeRule.runOnUiThread { viewModel.onInput(Input.HardDrop) }
        advance(SETTLE_MS)

        val score = state().score
        assertTrue("a hard drop scores", score > 0)
        assertTrue("TopBar did not run", runs.of(TOP_BAR) > 0)
        composeRule.onNodeWithText("$score").assertExists()
    }

    @Test
    fun theGameOverOverlayShowsTheFinishedGameAndGoesAwayWithANewOne() {
        composeRule.runOnUiThread { repeat(HARD_DROPS) { viewModel.onInput(Input.HardDrop) } }
        composeRule.advanceFramesUntil("game over") { state().status == GameStatus.GAME_OVER }
        advance(SETTLE_MS)

        val score = state().score
        assertTrue("hard drops score", score > 0)
        composeRule.onNode(hasText("$score") and hasAnyAncestor(hasTestTag(OVERLAY_TAG))).assertExists()

        composeRule.runOnUiThread { viewModel.restart() }
        advance(SETTLE_MS)
        assertEquals(0, composeRule.onAllNodesWithTag(OVERLAY_TAG).fetchSemanticsNodes().size)
    }

    @Test
    fun theScreenFollowsANewViewModel() {
        val other = newViewModel()
        composeRule.runOnUiThread {
            other.start()
            other.onInput(Input.HardDrop)
            other.advanceFrame(0L)
            other.advanceFrame(FRAME_NANOS)
            other.pause()
            viewModel = other
        }
        advance(SETTLE_MS)

        val score = state().score
        assertTrue("a hard drop scores", score > 0)
        composeRule.onNodeWithText("Paused").assertExists()
        composeRule.onNodeWithText("$score").assertExists()

        composeRule.runOnUiThread { other.resume() }
        advance(SETTLE_MS)
        assertEquals(0, composeRule.onAllNodesWithText("Paused").fetchSemanticsNodes().size)
    }

    private fun newViewModel(mode: GameMode = GameMode.MARATHON) =
        GameViewModel(configFactory = { GameConfig(seed = 1L, startLevel = START_LEVEL, mode = mode) })

    private fun fall(frames: Int = FRAMES) {
        repeat(frames) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }
    }

    /** The piece fell, in frames that each changed the snapshot, and nothing else happened. */
    private fun assertFell(before: GameSnapshot, after: GameSnapshot) {
        assertEquals(GameStatus.PLAYING, after.status)
        assertEquals("no lock", before.stats.pieces, after.stats.pieces)
        assertTrue("the piece did not fall", checkNotNull(after.active).y < checkNotNull(before.active).y)
        assertTrue("the game did not run", after.elapsedMs - before.elapsedMs >= MIN_PLAYED_MS)
    }

    private fun assertAtMost(max: Int, name: String) {
        val count = runs.of(name)
        assertTrue("$name ran $count times", count <= max)
    }

    private fun well(): IntArray {
        val bitmap = composeRule.onNodeWithTag(PLAYFIELD_TAG).captureToImage().asAndroidBitmap()
        return IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
    }

    private fun advance(millis: Long) {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    private fun state(): GameSnapshot = composeRule.runOnUiThread { viewModel.state.value }

    /**
     * Counts how often the body of a composable runs. The Compose compiler reports every run that
     * is not skipped, with the name of the function and its place in the source.
     */
    private class RunCounter : CompositionTracer {
        private val counts = mutableMapOf<String, Int>()

        @Synchronized
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            val name = info.substringBefore(" (")
            counts[name] = (counts[name] ?: 0) + 1
        }

        override fun traceEventEnd() = Unit

        override fun isTraceInProgress(): Boolean = true

        @Synchronized
        fun of(name: String): Int = counts[name] ?: 0

        @Synchronized
        fun clear() = counts.clear()
    }

    private object NoTracer : CompositionTracer {
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit

        override fun traceEventEnd() = Unit

        override fun isTraceInProgress(): Boolean = false
    }

    private companion object {
        const val SCREEN = "dev.aitris.game.GameScreen"
        const val TOP_BAR = "dev.aitris.game.TopBar"
        const val PLAYFIELD = "dev.aitris.game.Playfield"
        const val HUD = "dev.aitris.game.Hud"
        const val COLUMN = "dev.aitris.game.NextColumn"
        const val LIVE_COLUMN = "dev.aitris.game.LiveNextColumn"
        const val TIME = "dev.aitris.game.TimeNumber"

        /** [FRAMES] frames are about a second: at most ten new tenths, and one for the boundary. */
        val TIME_RUNS = 5..11
        const val OVERLAY_TAG = "gameOverOverlay"

        /** At this level a row takes about 355 ms, so the piece falls within [FRAMES] frames. */
        const val START_LEVEL = 5
        const val FRAMES = 60
        const val MAX_RUNS = 2

        /** At this level a soft drop moves about a row per frame: far from the floor after these. */
        const val SOFT_DROP_FRAMES = 15
        const val MIN_PLAYED_MS = 900L
        const val HARD_DROPS = 60
        const val SETTLE_MS = 100L
        const val FRAME_NANOS = 16_000_000L
    }
}
