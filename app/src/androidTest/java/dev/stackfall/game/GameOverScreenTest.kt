package dev.stackfall.game

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.TouchInjectionScope
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.advanceFramesUntil
import dev.stackfall.data.GameOverSummary
import dev.stackfall.data.GameRecords
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.engine.Rotation
import dev.stackfall.engine.SavedGame
import dev.stackfall.feedback.GameFeedback
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** How the game screen wires the game over overlay to its view model and to leaving. */
@RunWith(AndroidJUnit4::class)
class GameOverScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val records = GatedRecords()
    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) }, records = records)
    private var quits = 0
    private var backsLetThrough = 0

    @Before
    fun playToGameOver() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BackHandler { backsLetThrough++ }
            GameScreen(onQuit = { quits++ }, viewModel = viewModel, createFeedback = { SilentFeedback })
        }
        composeRule.advanceFramesUntil("a playing game") { status() == GameStatus.PLAYING }
        // The bars hide once the window has focus, which takes real time, and only in a frame after
        // that, hence the clock step. Hiding them later would recompose the screen and so show a rank
        // that it does not observe.
        composeRule.waitUntil(FULL_SCREEN_TIMEOUT_MS) {
            composeRule.mainClock.advanceTimeByFrame()
            isFullScreen()
        }
        topOut()
        // The buttons are open, and nothing is left to recompose when a test answers for the records.
        advance(BUTTONS_OPEN_MS)
    }

    @Test
    fun theOverlayIsUpBeforeTheRecordsAnswerAndTheRankAppearsWhenTheyDo() {
        assertOverlayWithoutRank()
        assertEquals(1, records.calls)

        answer(3)

        composeRule.onNodeWithText("3rd highest score").assertIsDisplayed()
    }

    @Test
    fun aScoreThatGetsNoRankStillHasTheOverlayAndPlayAgain() {
        answer(null)

        assertOverlayWithoutRank()
        composeRule.onNodeWithText("Play again").performClick()
        composeRule.advanceFramesUntil("a new game") { status() == GameStatus.PLAYING }
    }

    @Test
    fun playAgainStartsANewGameOnThisScreen() {
        composeRule.onNodeWithText("Play again").performClick()
        composeRule.advanceFramesUntil("a new game") { status() == GameStatus.PLAYING }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("gameOverOverlay").assertDoesNotExist()
        assertEquals(0, quits)
        assertEquals(1, records.calls)
    }

    @Test
    fun menuLeavesWithoutStartingANewGame() {
        composeRule.onNodeWithText("Menu").performClick()
        composeRule.waitForIdle()

        assertEquals(1, quits)
        assertEquals(GameStatus.GAME_OVER, status())
        assertEquals(1, records.calls)
    }

    @Test
    fun theSecondTapOfADoubleTapOnPlayAgainDoesNotRotateTheNewPiece() {
        composeRule.onNodeWithText("Play again").performClick()
        advance(SECOND_TAP_MS)
        val spawned = rotation()

        tapBoard()

        assertEquals(spawned, rotation())
        // The same tap does rotate once the double tap time has passed.
        advance(AFTER_DOUBLE_TAP_MS)
        tapBoard()
        assertNotEquals(spawned, rotation())
    }

    @Test
    fun aSecondGameOverOnThisScreenClosesTheButtonsAgain() {
        startNewGame()
        topOut()

        composeRule.onNodeWithText("Play again").performClick()
        composeRule.onNodeWithText("Menu").performClick()
        advance(SECOND_TAP_MS)

        assertEquals(GameStatus.GAME_OVER, status())
        assertEquals(0, quits)
        advance(BUTTONS_OPEN_MS)
        composeRule.onNodeWithText("Menu").performClick()
        composeRule.waitForIdle()
        assertEquals(1, quits)
    }

    @Test
    fun aFingerDownOnTheBoardAtGameOverDoesNotClickWhenItLiftsOverAButton() {
        for (button in listOf("Play again", "Menu")) {
            val target = composeRule.onNodeWithText(button).fetchSemanticsNode().boundsInRoot.center
            startNewGame()
            advance(AFTER_DOUBLE_TAP_MS)
            finger { down(boardPoint()) }
            topOut()
            advance(BUTTONS_OPEN_MS)

            finger { moveTo(target) }
            finger { up() }
            advance(SECOND_TAP_MS)

            assertEquals(button, GameStatus.GAME_OVER, status())
            assertEquals(button, 0, quits)
        }
    }

    @Test
    fun backIsLetThroughAsSoonAsTheGameIsOver() {
        startNewGame()
        topOut()

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        assertEquals(1, backsLetThrough)
    }

    @Test
    fun theButtonsOpenAfterAReturnFromTheBackground() {
        startNewGame()
        topOut()

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        advance(BUTTONS_OPEN_MS)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        advance(BUTTONS_OPEN_MS)
        composeRule.onNodeWithText("Menu").performClick()
        composeRule.waitForIdle()

        assertEquals(1, quits)
    }

    private fun topOut() {
        composeRule.runOnUiThread { repeat(HARD_DROPS) { viewModel.onInput(Input.HardDrop) } }
        composeRule.advanceFramesUntil("game over") { status() == GameStatus.GAME_OVER }
        // A few frames more, so that the overlay is up. Its buttons are still closed.
        advance(SECOND_TAP_MS)
    }

    /** "Play again" through the view model, so no finger is involved. */
    private fun startNewGame() {
        composeRule.runOnUiThread { viewModel.restart() }
        advance(SECOND_TAP_MS)
        assertEquals(GameStatus.PLAYING, status())
    }

    private fun finger(block: TouchInjectionScope.() -> Unit) {
        composeRule.onRoot().performTouchInput(block)
        composeRule.waitForIdle()
    }

    private fun boardPoint(): Offset =
        composeRule.onNodeWithTag(GESTURE_AREA_TAG).fetchSemanticsNode().boundsInRoot.center

    private fun answer(rank: Int?) {
        composeRule.runOnUiThread { records.answer.complete(GameOverSummary.Score(rank)) }
        advance(SECOND_TAP_MS)
    }

    private fun assertOverlayWithoutRank() {
        composeRule.onNodeWithTag("gameOverOverlay").assertIsDisplayed()
        composeRule.onNodeWithText("Play again").assertIsDisplayed()
        composeRule.onNodeWithText("Menu").assertIsDisplayed()
        composeRule.onNodeWithText("high", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    private fun advance(millis: Long) {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    private fun tapBoard() {
        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput { click() }
        advance(SECOND_TAP_MS)
    }

    private fun rotation(): Rotation = composeRule.runOnUiThread { checkNotNull(viewModel.state.value.active).rotation }

    private fun status(): GameStatus = composeRule.runOnUiThread { viewModel.state.value.status }

    private fun isFullScreen(): Boolean = composeRule.runOnUiThread {
        val window = composeRule.activity.window
        val insets = ViewCompat.getRootWindowInsets(window.decorView)
        composeRule.activity.hasWindowFocus() &&
            insets?.getInsets(WindowInsetsCompat.Type.systemBars()) == Insets.NONE
    }

    /** Answers only once [answer] is completed, as a disk write answers late. */
    private class GatedRecords : GameRecords {
        val answer = CompletableDeferred<GameOverSummary>()
        var calls = 0

        override suspend fun onGameOver(
            config: GameConfig,
            final: GameSnapshot,
            reason: GameOverReason,
        ): GameOverSummary {
            calls++
            return answer.await()
        }

        override suspend fun onPaused(saved: SavedGame) = Unit

        override suspend fun onAbandoned() = Unit
    }

    private object SilentFeedback : GameFeedback {
        override fun apply(settings: GameSettings) = Unit
        override fun onEvent(event: GameEvent) = Unit
        override fun update(status: GameStatus, resumed: Boolean) = Unit
        override fun release() = Unit
    }

    private companion object {
        /** Real time the window may take to get focus and lose its system bars on a loaded emulator. */
        const val FULL_SCREEN_TIMEOUT_MS = 10_000L

        /** More than enough to stack the spawn columns to the top. */
        const val HARD_DROPS = 60

        /** A few frames, well inside the double tap timeout. */
        const val SECOND_TAP_MS = 50L

        /** Longer than a double tap, after which the board takes touches again. */
        const val AFTER_DOUBLE_TAP_MS = 500L

        /** Longer than the buttons of the overlay stay closed. */
        const val BUTTONS_OPEN_MS = 700L
    }
}
