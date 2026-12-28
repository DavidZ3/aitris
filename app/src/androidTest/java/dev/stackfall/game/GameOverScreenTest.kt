package dev.stackfall.game

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.advanceFramesUntil
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreStore
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.feedback.GameFeedback
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** How the game screen wires the game over overlay to its view model and to leaving. */
@RunWith(AndroidJUnit4::class)
class GameOverScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val store = RankThreeStore()
    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) }, highScores = store)
    private var quits = 0

    @Before
    fun playToGameOver() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            GameScreen(onQuit = { quits++ }, viewModel = viewModel, createFeedback = { SilentFeedback })
        }
        composeRule.advanceFramesUntil("a playing game") { status() == GameStatus.PLAYING }
        composeRule.runOnUiThread { repeat(HARD_DROPS) { viewModel.onInput(Input.HardDrop) } }
        composeRule.advanceFramesUntil("game over") { status() == GameStatus.GAME_OVER }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    @Test
    fun showsTheRankOfTheSavedScore() {
        composeRule.onNodeWithText("New high score! #3").assertExists()
        assertEquals(1, store.submits)
    }

    @Test
    fun playAgainStartsANewGameOnThisScreen() {
        composeRule.onNodeWithText("Play again").performClick()
        composeRule.advanceFramesUntil("a new game") { status() == GameStatus.PLAYING }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("gameOverOverlay").assertDoesNotExist()
        assertEquals(0, quits)
        assertEquals(1, store.submits)
    }

    @Test
    fun menuLeavesWithoutStartingANewGame() {
        composeRule.onNodeWithText("Menu").performClick()
        composeRule.waitForIdle()

        assertEquals(1, quits)
        assertEquals(GameStatus.GAME_OVER, status())
        assertEquals(1, store.submits)
    }

    private fun status(): GameStatus = composeRule.runOnUiThread { viewModel.state.value.status }

    private class RankThreeStore : HighScoreStore {
        var submits = 0
        override val scores = MutableStateFlow(emptyList<HighScore>())

        override suspend fun submit(score: HighScore): Int {
            submits++
            return 3
        }
    }

    private object SilentFeedback : GameFeedback {
        override fun onEvent(event: GameEvent) = Unit
        override fun update(status: GameStatus, resumed: Boolean) = Unit
        override fun release() = Unit
    }

    private companion object {
        /** More than enough to stack the spawn columns to the top. */
        const val HARD_DROPS = 60
    }
}
