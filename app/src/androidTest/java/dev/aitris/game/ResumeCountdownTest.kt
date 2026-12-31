package dev.stackfall.game

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.MainActivity
import dev.stackfall.PLAYFIELD_TAG
import dev.stackfall.advanceFramesUntil
import dev.stackfall.awaitFullScreen
import dev.stackfall.engine.Board
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.PieceType
import dev.stackfall.startGameFromMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val COUNTDOWN_TAG = "countdown"

/** Long enough for the screen to react to a change of the game: a few frames. */
private const val SETTLE_MS = 100L

/** Longer than the transition from the menu, and than a double tap. */
private const val OPENED_MS = 1_000L

/** How long each number shows, as the issue says it. */
private const val STEP_MS = 600L

/** How far before and after a change of the number the tests look. */
private const val MARGIN_MS = 50L

/** The whole countdown. */
private const val COUNTDOWN_MS = 1_800L

/** Far longer than a countdown: one that was not cancelled has fired by then. */
private const val LONG_AFTER_MS = 5_000L

private fun ComposeTestRule.settle(millis: Long = SETTLE_MS) {
    waitForIdle()
    mainClock.advanceTimeBy(millis)
    waitForIdle()
}

private fun ComposeTestRule.countdowns(): Int = onAllNodesWithTag(COUNTDOWN_TAG).fetchSemanticsNodes().size

private fun ComposeTestRule.pausedTitles(): Int = onAllNodesWithText("Paused").fetchSemanticsNodes().size

/** The countdown before a resume. See APP.md section 6. */
@RunWith(AndroidJUnit4::class)
class ResumeCountdownTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })
    private var backsLetThrough = 0

    /** Clock time of the latest click on "Resume". */
    private var resumedAt = 0L

    @Before
    fun showPausedGame() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BackHandler { backsLetThrough++ }
            GameScreen(onQuit = {}, viewModel = viewModel)
        }
        // The bars hide after the window has focus, which resizes the well.
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.settle(OPENED_MS)
        // An O piece would look the same after a rotation.
        assertNotEquals(PieceType.O, checkNotNull(state().active).type)
        click("Pause")
    }

    @Test
    fun showsThreeTwoOneAndPlaysOnlyAfterOne() {
        startCountdown()

        assertShowsAt(STEP_MS - MARGIN_MS, "3")
        assertShowsAt(STEP_MS + MARGIN_MS, "2")
        assertShowsAt(2 * STEP_MS - MARGIN_MS, "2")
        assertShowsAt(2 * STEP_MS + MARGIN_MS, "1")
        assertShowsAt(COUNTDOWN_MS - MARGIN_MS, "1")

        advanceTo(COUNTDOWN_MS + MARGIN_MS)
        assertEquals(GameStatus.PLAYING, state().status)
        assertEquals(0, composeRule.countdowns())
    }

    @Test
    fun theOverlayDoesNotComeBackBetweenOneAndThePlayingGame() {
        startCountdown()
        advanceTo(COUNTDOWN_MS - MARGIN_MS)

        while (composeRule.mainClock.currentTime - resumedAt < COUNTDOWN_MS + 4 * MARGIN_MS) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            assertEquals(0, composeRule.pausedTitles())
        }
        assertEquals(GameStatus.PLAYING, state().status)
    }

    @Test
    fun theNumberIsCenteredOverTheWellWithoutTheOverlay() {
        startCountdown()
        composeRule.settle()

        assertEquals(0, composeRule.pausedTitles())
        val number = composeRule.onNodeWithTag(COUNTDOWN_TAG).fetchSemanticsNode().boundsInRoot.center
        val well = composeRule.onNodeWithTag(PLAYFIELD_TAG).fetchSemanticsNode().boundsInRoot.center
        assertEquals(well.x, number.x, 2f)
        assertEquals(well.y, number.y, 2f)
    }

    @Test
    fun nothingFallsAndNoTimeCountsDuringTheCountdown() {
        val paused = state()
        startCountdown()

        advanceTo(COUNTDOWN_MS - MARGIN_MS)

        assertEquals(paused.active, state().active)
        assertEquals(paused.elapsedMs, state().elapsedMs)
        assertEquals(paused, state())
    }

    @Test
    fun swipesAndTapsDuringTheCountdownChangeNothingThenOrLater() {
        val paused = state()
        val cell = cellWidth()
        startCountdown()
        composeRule.settle()

        finger { click(center) }
        finger {
            down(center)
            moveBy(Offset(cell * 3, 0f))
            up()
        }
        finger { flickDown(cell) }
        finger {
            down(center)
            moveBy(Offset(0f, -cell * 4), delayMillis = 100)
            up()
        }
        composeRule.settle()
        assertEquals(paused, state())

        advanceTo(COUNTDOWN_MS + OPENED_MS / 2)
        assertEquals(GameStatus.PLAYING, state().status)
        assertUntouched(paused)
    }

    @Test
    fun aFingerAlreadyDownWhenTheGameResumesCannotMoveThePiece() {
        val paused = state()
        startCountdown()
        composeRule.settle()
        finger { down(center) }
        advanceTo(COUNTDOWN_MS + OPENED_MS / 2)

        finger { moveBy(Offset(cellWidth() * 3, 0f)) }
        finger { up() }
        composeRule.settle()

        assertUntouched(paused)
    }

    @Test
    fun aFingerAlreadyDownWhenTheGameResumesCannotDropThePiece() {
        val paused = state()
        startCountdown()
        composeRule.settle()
        finger { down(center) }
        advanceTo(COUNTDOWN_MS + OPENED_MS / 2)

        val cell = cellWidth()
        finger {
            repeat(3) { moveBy(Offset(0f, cell * 2), delayMillis = 20) }
            up()
        }
        composeRule.settle()

        assertUntouched(paused)
    }

    @Test
    fun aSwipeStartedRightAfterOneMovesThePiece() {
        assertASwipeRightAfterOneMovesThePiece()
    }

    @Test
    fun aSwipeStartedRightAfterOneMovesThePieceAlsoAfterAnEarlierRestart() {
        click("Restart")
        composeRule.settle(OPENED_MS)
        click("Pause")

        assertASwipeRightAfterOneMovesThePiece()
    }

    @Test
    fun leavingTheForegroundCancelsTheCountdown() {
        val paused = state()
        startCountdown()
        assertShowsAt(STEP_MS + MARGIN_MS, "2")

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.settle(LONG_AFTER_MS)
        assertEquals(paused, state())
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.settle(LONG_AFTER_MS)

        assertCancelled(paused)
    }

    @Test
    fun backCancelsTheCountdownAndTheNextBackIsLetThrough() {
        val paused = state()
        startCountdown()
        assertShowsAt(STEP_MS + MARGIN_MS, "2")

        back()
        assertEquals(0, backsLetThrough)
        composeRule.settle(LONG_AFTER_MS)
        assertCancelled(paused)

        back()
        assertEquals(1, backsLetThrough)
    }

    @Test
    fun thePauseButtonCancelsTheCountdown() {
        val paused = state()
        startCountdown()
        assertShowsAt(STEP_MS + MARGIN_MS, "2")

        click("Pause")
        composeRule.settle(LONG_AFTER_MS)

        assertCancelled(paused)
    }

    @Test
    fun resumeAfterACancelledCountdownStartsFromThree() {
        startCountdown()
        assertShowsAt(STEP_MS + MARGIN_MS, "2")
        back()

        startCountdown()

        assertShowsAt(STEP_MS - MARGIN_MS, "3")
        assertShowsAt(COUNTDOWN_MS - MARGIN_MS, "1")
        advanceTo(COUNTDOWN_MS + MARGIN_MS)
        assertEquals(GameStatus.PLAYING, state().status)
    }

    @Test
    fun twoClicksOnResumeStartOneCountdown() {
        val paused = state()
        val resume = composeRule.onNodeWithText("Resume").fetchSemanticsNode()
        // Both before the overlay can leave, as two quick taps within one frame.
        composeRule.runOnUiThread {
            val onClick = checkNotNull(resume.config[SemanticsActions.OnClick].action)
            onClick()
            onClick()
        }
        composeRule.settle()

        back()
        composeRule.settle(LONG_AFTER_MS)

        assertCancelled(paused)
    }

    @Test
    fun restartShowsNoCountdown() {
        click("Restart")

        assertEquals(0, composeRule.countdowns())
        assertEquals(GameStatus.PLAYING, state().status)
    }

    private fun assertASwipeRightAfterOneMovesThePiece() {
        val paused = checkNotNull(state().active)
        startCountdown()
        composeRule.advanceFramesUntil("the resumed game") { state().status == GameStatus.PLAYING }
        // A few frames for the screen to follow, well inside the time of a double tap.
        composeRule.settle()

        finger {
            down(center)
            moveBy(Offset(cellWidth() * 2, 0f))
            up()
        }
        composeRule.settle()

        assertTrue(checkNotNull(state().active).x > paused.x)
    }

    private fun startCountdown() {
        composeRule.waitForIdle()
        resumedAt = composeRule.mainClock.currentTime
        composeRule.onNodeWithText("Resume").performSemanticsAction(SemanticsActions.OnClick)
    }

    /** Advances the clock to [millis] after the click on "Resume", or less than a frame further. */
    private fun advanceTo(millis: Long) {
        composeRule.settle(resumedAt + millis - composeRule.mainClock.currentTime)
    }

    private fun assertShowsAt(millis: Long, number: String) {
        advanceTo(millis)
        composeRule.onNodeWithTag(COUNTDOWN_TAG).assertTextEquals(number)
        assertEquals("at $millis ms", GameStatus.PAUSED, state().status)
    }

    /** The overlay is back and the game is as it was at the pause. */
    private fun assertCancelled(paused: GameSnapshot) {
        assertEquals(paused, state())
        assertEquals(0, composeRule.countdowns())
        assertEquals(1, composeRule.pausedTitles())
    }

    /** Nothing but gravity has acted on the piece since [paused]. */
    private fun assertUntouched(paused: GameSnapshot) {
        val before = checkNotNull(paused.active)
        val after = checkNotNull(state().active)
        assertEquals(before.x, after.x)
        assertEquals(before.rotation, after.rotation)
        assertEquals(Board.empty(), state().board)
        assertEquals(0L, state().score)
        assertNull(state().hold)
    }

    private fun TouchInjectionScope.flickDown(cell: Float) {
        down(center)
        repeat(3) { moveBy(Offset(0f, cell * 2), delayMillis = 20) }
        up()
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

    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.settle()
    }

    private fun state(): GameSnapshot = composeRule.runOnUiThread { viewModel.state.value }

    private fun cellWidth(): Float =
        composeRule.onNodeWithTag(PLAYFIELD_TAG).fetchSemanticsNode().size.width / 10f
}

/** The countdown in the real app, reached through the menu. */
@RunWith(AndroidJUnit4::class)
class ResumeCountdownAppTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun recreatingTheActivityDuringTheCountdownLeavesTheGamePausedUnderTheOverlay() {
        composeRule.mainClock.autoAdvance = false
        composeRule.startGameFromMenu()
        composeRule.settle(OPENED_MS)
        composeRule.onNodeWithContentDescription("Pause").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.settle()
        composeRule.onNodeWithText("Resume").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.settle(STEP_MS + MARGIN_MS)
        composeRule.onNodeWithTag(COUNTDOWN_TAG).assertTextEquals("2")

        composeRule.activityRule.scenario.recreate()
        composeRule.advanceFramesUntil("the pause overlay") { composeRule.pausedTitles() == 1 }
        composeRule.settle(LONG_AFTER_MS)

        assertEquals(1, composeRule.pausedTitles())
        assertEquals(0, composeRule.countdowns())
    }
    @Test
    fun leavingTheForegroundWhileTheScreenIsStillOpeningCancelsTheCountdown() {
        composeRule.mainClock.autoAdvance = false
        composeRule.startGameFromMenu()
        // The screen is still fading in, so it is not resumed and will get ON_STOP, not ON_PAUSE.
        composeRule.onNodeWithContentDescription("Pause").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.settle()
        composeRule.onNodeWithText("Resume").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.settle()
        assertEquals(1, composeRule.countdowns())

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.settle(LONG_AFTER_MS)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.settle(OPENED_MS)

        assertEquals(1, composeRule.pausedTitles())
        assertEquals(0, composeRule.countdowns())
    }
}
