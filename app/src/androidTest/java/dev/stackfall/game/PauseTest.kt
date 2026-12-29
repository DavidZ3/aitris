package dev.stackfall.game

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.MainActivity
import dev.stackfall.PLAYFIELD_TAG
import dev.stackfall.advanceFramesUntil
import dev.stackfall.engine.ActivePiece
import dev.stackfall.engine.Board
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.engine.PieceType
import dev.stackfall.engine.Rotation
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.startGameFromMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Long enough for the screen to react to a change of the game: a few frames. */
private const val SETTLE_MS = 100L

/** Longer than the transition from the menu, after which the game screen is resumed. */
private const val OPENED_MS = 1_000L

/** The whole countdown before a resume. */
private const val COUNTDOWN_MS = 3 * COUNTDOWN_STEP_MS

/** Longer than a double tap, after which the board takes touches again. */
private const val AFTER_DOUBLE_TAP_MS = 500L

/** Real time the window may take to get focus and lose its system bars on a loaded emulator. */
private const val FULL_SCREEN_TIMEOUT_MS = 10_000L

/** Late in a double tap, and still inside it: the board must be closed. */
private const val SECOND_TAP_MS = 250L

/** How long a finger stays down after "Resume": about one row of gravity, twenty of soft drop. */
private const val HELD_AFTER_RESUME_MS = 1_000L

/** The most rows gravity alone covers in [HELD_AFTER_RESUME_MS] and the frames around it. */
private const val MAX_GRAVITY_ROWS = 2

private fun View.anyKeepsScreenOn(): Boolean =
    keepScreenOn || (this is ViewGroup && (0 until childCount).any { getChildAt(it).anyKeepsScreenOn() })

private fun ComposeTestRule.settle(millis: Long = SETTLE_MS) {
    waitForIdle()
    mainClock.advanceTimeBy(millis)
    waitForIdle()
}

private fun ComposeTestRule.count(text: String): Int = onAllNodesWithText(text).fetchSemanticsNodes().size

/** Pausing in the real app, reached through the menu. See APP.md sections 6 and 12. */
@RunWith(AndroidJUnit4::class)
class PauseTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun startGame() {
        composeRule.mainClock.autoAdvance = false
        composeRule.startGameFromMenu()
        composeRule.settle(OPENED_MS)
    }

    @Test
    fun pauseShowsTheOverlayAndResumeRemovesIt() {
        assertEquals(0, composeRule.count("Resume"))

        pause()
        assertEquals(1, composeRule.count("Resume"))

        composeRule.onNodeWithText("Resume").performClick()
        composeRule.settle()
        assertEquals(0, composeRule.count("Resume"))
        composeRule.settle(COUNTDOWN_MS)
        assertEquals(0, composeRule.count("Resume"))
        assertTrue(keepsScreenOn())
    }

    @Test
    fun quitToMenuShowsTheMenu() {
        pause()

        composeRule.onNodeWithText("Quit to menu").performClick()

        composeRule.advanceFramesUntil("the menu") { composeRule.count("Play") == 1 && composeRule.count("Paused") == 0 }
        assertFalse(keepsScreenOn())
    }

    @Test
    fun backWhilePlayingPauses() {
        back()

        assertEquals(1, composeRule.count("Resume"))
    }

    @Test
    fun backWhilePausedLeavesToTheMenu() {
        back()

        back()

        composeRule.advanceFramesUntil("the menu") { composeRule.count("Play") == 1 && composeRule.count("Paused") == 0 }
    }

    @Test
    fun leavingTheForegroundPauses() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.settle()

        assertEquals(1, composeRule.count("Resume"))
    }

    @Test
    fun leavingTheForegroundWhileTheScreenIsStillOpeningPauses() {
        pause()
        composeRule.onNodeWithText("Quit to menu").performClick()
        composeRule.advanceFramesUntil("the menu") { composeRule.count("Play") == 1 && composeRule.count("Paused") == 0 }
        composeRule.settle(OPENED_MS)
        composeRule.startGameFromMenu()

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.settle(OPENED_MS)

        assertEquals(1, composeRule.count("Resume"))
    }

    @Test
    fun screenIsKeptOnOnlyWhilePlaying() {
        assertTrue(keepsScreenOn())

        pause()
        assertFalse(keepsScreenOn())

        composeRule.onNodeWithText("Resume").performClick()
        composeRule.settle(COUNTDOWN_MS + SETTLE_MS)
        assertTrue(keepsScreenOn())
    }

    private fun pause() {
        composeRule.onNodeWithContentDescription("Pause").performClick()
        composeRule.settle()
    }

    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.settle()
    }

    private fun keepsScreenOn(): Boolean =
        composeRule.runOnUiThread { composeRule.activity.window.decorView.anyKeepsScreenOn() }
}

/**
 * The game screen with a view model the test owns, so the game state can be read: what a pause does
 * to touches, double taps, game over and leaving the screen. A second Back handler under the screen
 * counts the Back presses that the screen lets through.
 */
@RunWith(AndroidJUnit4::class)
class PauseScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })
    private val feedback = StatusFeedback()
    private var shown by mutableStateOf(true)
    private var quits = 0
    private var backsLetThrough = 0

    @Before
    fun showScreen() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BackHandler { backsLetThrough++ }
            if (shown) {
                GameScreen(
                    onQuit = {
                        quits++
                        shown = false
                    },
                    viewModel = viewModel,
                    createFeedback = { feedback },
                )
            }
        }
        // The bars hide once the window has focus, which takes real time and not test clock time.
        // That resizes the well, and a resize ends a gesture in progress.
        composeRule.waitUntil(FULL_SCREEN_TIMEOUT_MS) { isFullScreen() }
        composeRule.settle(AFTER_DOUBLE_TAP_MS)
        // An O piece would look the same after a rotation.
        assertNotEquals(PieceType.O, checkNotNull(state().active).type)
    }

    @Test
    fun fingerDownAtThePauseCannotMoveThePieceAfterResume() {
        val before = holdFingerThroughPauseAndResume()

        finger { moveBy(Offset(cellWidth() * 3, 0f)) }
        finger { up() }
        composeRule.settle()

        assertEquals(before.x, checkNotNull(state().active).x)
    }

    @Test
    fun fingerDownAtThePauseCannotDropThePieceAfterResume() {
        holdFingerThroughPauseAndResume()

        val cell = cellWidth()
        finger {
            repeat(3) { moveBy(Offset(0f, cell * 2), delayMillis = 20) }
            up()
        }
        composeRule.settle()

        assertEquals("nothing may lock", Board.empty(), state().board)
        assertEquals(0L, state().score)
    }

    @Test
    fun fingerDownAtThePauseCannotHoldThePieceAfterResume() {
        holdFingerThroughPauseAndResume()

        val cell = cellWidth()
        finger {
            moveBy(Offset(0f, -cell * 4), delayMillis = 100)
            up()
        }
        composeRule.settle()

        assertNull(state().hold)
    }

    @Test
    fun softDropHeldAtThePauseDoesNotContinueAfterResume() {
        finger {
            down(center)
            moveBy(Offset(0f, cellWidth() * 2), delayMillis = 20)
        }
        composeRule.advanceFramesUntil("a soft drop row") { state().score > 0 }
        click("Pause")
        val paused = state()

        resume()
        composeRule.settle(HELD_AFTER_RESUME_MS)

        val after = state()
        assertEquals(GameStatus.PLAYING, after.status)
        assertEquals("no soft drop rows", paused.score, after.score)
        val fallen = checkNotNull(after.active).y - checkNotNull(paused.active).y
        assertTrue("gravity alone, but fell $fallen rows", abs(fallen) <= MAX_GRAVITY_ROWS)
    }

    @Test
    fun fingerPutOnTheOverlayNeverReachesTheBoard() {
        click("Pause")
        val before = checkNotNull(state().active)
        finger { down(center) }
        composeRule.settle()
        resume()

        finger { moveBy(Offset(cellWidth() * 3, 0f)) }
        finger { up() }
        composeRule.settle()

        assertEquals(before.x, checkNotNull(state().active).x)
        assertEquals(before.rotation, checkNotNull(state().active).rotation)
    }

    @Test
    fun tapsOnTheOverlayDoNothingToTheGame() {
        click("Pause")
        val before = state()

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput { click(Offset(width * 0.9f, height * 0.9f)) }
        composeRule.settle(AFTER_DOUBLE_TAP_MS)

        assertEquals(before, state())
    }

    @Test
    fun newGestureWorksAfterResume() {
        click("Pause")
        resume()
        val before = checkNotNull(state().active)

        finger {
            down(center)
            moveBy(Offset(cellWidth() * 2, 0f))
            up()
        }
        composeRule.settle()

        assertTrue(checkNotNull(state().active).x > before.x)
    }

    @Test
    fun doubleTapOnResumeDoesNotRotateThePiece() {
        click("Pause")
        val resume = centerOf("Resume")

        tap(resume)
        composeRule.settle(SECOND_TAP_MS)
        tap(resume)
        composeRule.settle(COUNTDOWN_MS)

        assertEquals(GameStatus.PLAYING, state().status)
        assertEquals(Rotation.SPAWN, checkNotNull(state().active).rotation)
        // The same tap, later, is an ordinary tap on the board.
        composeRule.settle(AFTER_DOUBLE_TAP_MS)
        tap(resume)
        composeRule.settle()
        assertNotEquals(Rotation.SPAWN, checkNotNull(state().active).rotation)
    }

    @Test
    fun doubleTapOnRestartRestartsAndDoesNotRotateTheNewPiece() {
        input(Input.HardDrop)
        click("Pause")
        val restart = centerOf("Restart")

        tap(restart)
        composeRule.settle(SECOND_TAP_MS)
        tap(restart)
        composeRule.settle()

        assertEquals(GameStatus.PLAYING, state().status)
        assertEquals(Board.empty(), state().board)
        assertEquals(Rotation.SPAWN, checkNotNull(state().active).rotation)
    }

    @Test
    fun doubleTapOnThePauseButtonLeavesTheGamePaused() {
        val button = composeRule.onNodeWithTag("pauseButton").fetchSemanticsNode().boundsInRoot.center

        tap(button)
        composeRule.settle()
        tap(button)
        composeRule.settle()

        assertEquals(GameStatus.PAUSED, state().status)
        assertEquals(1, composeRule.count("Paused"))
    }

    @Test
    fun restartStartsANewGame() {
        input(Input.HardDrop)
        assertTrue(state().score > 0)
        click("Pause")

        click("Restart")

        assertEquals(GameStatus.PLAYING, state().status)
        assertEquals(0L, state().score)
        assertEquals(Board.empty(), state().board)
        assertEquals(0, composeRule.count("Paused"))
    }

    @Test
    fun quitCallsOnQuitAndStopsTheGameAndTheScreenFlag() {
        click("Pause")

        click("Quit to menu")

        assertEquals(1, quits)
        assertFalse(keepsScreenOn())
        assertEquals(1, feedback.releases)
        // With the frame loop gone, a resumed game does not move.
        composeRule.runOnUiThread { viewModel.resume() }
        val before = state()
        composeRule.settle(3_000L)
        assertEquals(before, state())
    }

    @Test
    fun leavingAPlayingScreenClearsTheScreenFlag() {
        assertTrue(keepsScreenOn())

        composeRule.runOnUiThread { shown = false }
        composeRule.settle()

        assertFalse(keepsScreenOn())
    }

    @Test
    fun feedbackFollowsThePauseButtonBackAndResume() {
        click("Pause")
        assertEquals(GameStatus.PAUSED, feedback.status)

        resume()
        assertEquals(GameStatus.PLAYING, feedback.status)

        back()
        assertEquals(GameStatus.PAUSED, feedback.status)
    }

    @Test
    fun backPausesFirstAndIsLetThroughWhenPaused() {
        back()
        assertEquals(GameStatus.PAUSED, state().status)
        assertEquals(0, backsLetThrough)

        back()
        assertEquals(1, backsLetThrough)
        assertEquals(GameStatus.PAUSED, state().status)
    }

    @Test
    fun atGameOverPauseDoesNothingAndBackIsLetThrough() {
        repeat(MAX_DROPS) {
            if (state().status != GameStatus.GAME_OVER) input(Input.HardDrop)
        }
        assertEquals(GameStatus.GAME_OVER, state().status)
        assertFalse(keepsScreenOn())

        click("Pause")
        assertEquals(GameStatus.GAME_OVER, state().status)
        assertEquals(0, composeRule.count("Paused"))

        back()
        assertEquals(1, backsLetThrough)
        assertEquals(0, composeRule.count("Paused"))
    }

    /**
     * Puts a finger on the board, pauses and resumes while it stays there, and returns the active
     * piece at that point. The buttons are used through semantics, which leaves the finger alone.
     */
    private fun holdFingerThroughPauseAndResume(): ActivePiece {
        finger { down(center) }
        composeRule.settle()
        click("Pause")
        resume()
        assertEquals(GameStatus.PLAYING, state().status)
        return checkNotNull(state().active)
    }

    private fun finger(block: TouchInjectionScope.() -> Unit) {
        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput(block)
    }

    private fun click(button: String) {
        val node = if (button == "Pause") {
            composeRule.onNodeWithContentDescription(button)
        } else {
            composeRule.onNodeWithText(button)
        }
        node.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.settle()
    }

    /** Clicks "Resume" and waits for the countdown to end. */
    private fun resume() {
        click("Resume")
        composeRule.settle(COUNTDOWN_MS)
    }

    private fun tap(position: Offset) {
        composeRule.onRoot().performTouchInput { click(position) }
    }

    private fun centerOf(text: String): Offset =
        composeRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.center

    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.settle()
    }

    private fun input(input: Input) {
        composeRule.runOnUiThread { viewModel.onInput(input) }
        composeRule.settle()
    }

    private fun state(): GameSnapshot = composeRule.runOnUiThread { viewModel.state.value }

    private fun cellWidth(): Float =
        composeRule.onNodeWithTag(PLAYFIELD_TAG).fetchSemanticsNode().size.width / 10f

    private fun isFullScreen(): Boolean = composeRule.runOnUiThread {
        val window = composeRule.activity.window
        val insets = ViewCompat.getRootWindowInsets(window.decorView)
        composeRule.activity.hasWindowFocus() &&
            insets?.getInsets(WindowInsetsCompat.Type.systemBars()) == Insets.NONE
    }

    private fun keepsScreenOn(): Boolean =
        composeRule.runOnUiThread { composeRule.activity.window.decorView.anyKeepsScreenOn() }

    private class StatusFeedback : GameFeedback {
        var status: GameStatus? = null
        var releases = 0

        override fun onEvent(event: GameEvent) = Unit

        override fun update(status: GameStatus, resumed: Boolean) {
            this.status = status
        }

        override fun release() {
            releases++
        }
    }

    private companion object {
        const val MAX_DROPS = 100
    }
}
