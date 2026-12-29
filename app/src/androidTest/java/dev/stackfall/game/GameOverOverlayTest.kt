package dev.stackfall.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.data.GameOverSummary
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameOverReason
import dev.stackfall.ui.theme.DuskPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The game over overlay alone, over something clickable that must get none of its touches. */
@RunWith(AndroidJUnit4::class)
class GameOverOverlayTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val marathon =
        Game(GameConfig(seed = 1L)).snapshot().copy(score = 12345L, level = 4, lines = 31)
    private var snapshot by mutableStateOf(marathon)
    private var summary by mutableStateOf<GameOverSummary>(GameOverSummary.None)
    private var playAgains = 0
    private var menus = 0
    private var clicksBehind = 0

    @Before
    fun showOverlay() {
        composeRule.setContent {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().clickable { clicksBehind++ })
                GameOverOverlay(
                    snapshot = snapshot,
                    summary = summary,
                    palette = DuskPalette,
                    onPlayAgain = { playAgains++ },
                    onMenu = { menus++ },
                )
            }
        }
    }

    @Test
    fun showsTheResultWithoutASummary() {
        composeRule.onNodeWithTag("gameOverOverlay").assertExists()
        composeRule.onNodeWithText("Game over").assertExists()
        composeRule.onNodeWithText("12345").assertExists()
        composeRule.onNodeWithText("Level 4  ·  31 lines").assertExists()
        composeRule.onNodeWithText("New high score", substring = true).assertDoesNotExist()
    }

    @Test
    fun showsNoRankLineForAScoreOutsideTheTable() {
        summary = GameOverSummary.Score(null)

        composeRule.onNodeWithText("Game over").assertExists()
        composeRule.onNodeWithText("New high score", substring = true).assertDoesNotExist()
    }

    @Test
    fun showsTheRankWhenThereIsOne() {
        summary = GameOverSummary.Score(3)

        composeRule.onNodeWithText("New high score! #3").assertExists()
    }

    @Test
    fun showsTheFourTextsOfAMarathonTopToBottom() {
        summary = GameOverSummary.Score(3)

        assertTopToBottom("Game over", "12345", "Level 4  ·  31 lines", "New high score! #3")
    }

    @Test
    fun showsTheFourTextsOfAReachedSprintGoal() {
        snapshot = sprint(GameOverReason.GOAL_REACHED, lines = 40)

        assertTopToBottom("Sprint complete", "1:01.23", "40 lines")
        composeRule.onNodeWithText("New best time", substring = true).assertDoesNotExist()

        summary = GameOverSummary.SprintPlace(1)

        assertTopToBottom("Sprint complete", "1:01.23", "40 lines", "New best time! #1")
        composeRule.onNodeWithText("Game over").assertDoesNotExist()
    }

    @Test
    fun showsTheTextsOfAMissedSprintGoal() {
        snapshot = sprint(GameOverReason.BLOCK_OUT, lines = 27)

        assertTopToBottom("Game over", "27 lines", "Goal not reached")
        composeRule.onNodeWithText("1:01.23").assertDoesNotExist()
        composeRule.onNodeWithText("New", substring = true).assertDoesNotExist()
    }

    private fun sprint(reason: GameOverReason, lines: Int) =
        Game(GameConfig(seed = 1L, mode = GameMode.SPRINT)).snapshot()
            .copy(gameOverReason = reason, lines = lines, elapsedMs = 61_230L)

    /** Each of [texts] is shown, above the next one. */
    private fun assertTopToBottom(vararg texts: String) {
        val bounds = texts.map { composeRule.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        bounds.zipWithNext().forEach { (upper, lower) ->
            assertTrue("out of order: ${texts.toList()}", upper.bottom <= lower.top)
        }
    }

    @Test
    fun playAgainCallsOnlyOnPlayAgain() {
        composeRule.onNodeWithText("Play again").performClick()

        assertCalls(playAgains = 1, menus = 0)
    }

    @Test
    fun menuCallsOnlyOnMenu() {
        composeRule.onNodeWithText("Menu").performClick()

        assertCalls(playAgains = 0, menus = 1)
    }

    @Test
    fun touchesBesideTheButtonsDoNotReachWhatIsUnderneath() {
        composeRule.onRoot().performTouchInput {
            click(Offset(1f, 1f))
            advanceEventTime(500L)
            click(Offset(width - 2f, height - 2f))
        }
        composeRule.onNodeWithText("Game over").performTouchInput { click() }

        assertCalls(playAgains = 0, menus = 0)
    }

    private fun assertCalls(playAgains: Int, menus: Int) {
        composeRule.waitForIdle()
        assertEquals("onPlayAgain", playAgains, this.playAgains)
        assertEquals("onMenu", menus, this.menus)
        assertEquals("clicks behind", 0, clicksBehind)
    }
}
