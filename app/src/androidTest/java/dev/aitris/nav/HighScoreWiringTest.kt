package dev.stackfall.nav

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.advanceFramesUntil
import dev.stackfall.data.GameOverSummary
import dev.stackfall.data.appGraph
import dev.stackfall.data.dataStore
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.game.GameViewModel
import dev.stackfall.isPlayfieldShown
import dev.stackfall.startGameFromMenu
import dev.stackfall.ui.scores.SCORE_ROW_TAG
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** More than enough hard drops to stack the spawn columns to the top. */
private const val HARD_DROPS = 60

/** Longer than a screen transition, after which the new screen is resumed. */
private const val OPENED_MS = 1_000L

private const val SAVE_TIMEOUT_MS = 5_000L

/** The GAME route saves into the app's real high score table, which the High scores screen shows. */
@RunWith(AndroidJUnit4::class)
class HighScoreWiringTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    @Before
    fun showApp() {
        clearScores()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            navController = rememberNavController()
            StackfallNavHost(navController)
        }
        composeRule.waitForIdle()
    }

    @After
    fun clearScores() {
        runBlocking {
            composeRule.activity.applicationContext.dataStore.edit { it.remove(stringPreferencesKey("high_scores")) }
        }
    }

    @Test
    fun aFinishedGameOnTheGameRouteIsOnTheHighScoreTable() {
        composeRule.startGameFromMenu()
        settle()
        val viewModel = composeRule.runOnUiThread {
            ViewModelProvider(navController.getBackStackEntry(Routes.GAME))[GameViewModel::class.java]
        }
        composeRule.runOnUiThread { repeat(HARD_DROPS) { viewModel.onInput(Input.HardDrop) } }
        composeRule.advanceFramesUntil("game over") {
            composeRule.runOnUiThread { viewModel.state.value.status } == GameStatus.GAME_OVER
        }
        composeRule.waitUntil(SAVE_TIMEOUT_MS) { viewModel.gameOverSummary.value == GameOverSummary.Score(1) }
        settle()

        composeRule.onNodeWithText("Menu").performClick()
        composeRule.advanceFramesUntil("the menu") { !composeRule.isPlayfieldShown() }
        settle()
        composeRule.onNodeWithText("High scores").performClick()
        settle()

        composeRule.advanceFramesUntil("a score row") {
            composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(SCORE_ROW_TAG).assertTextContains(viewModel.state.value.score.toString())
    }

    /** A second graph would have a second lock, and records of different games could overtake each other. */
    @Test
    fun theGameRouteRecordsIntoTheGraphOfTheProcessByDefault() {
        composeRule.startGameFromMenu()
        settle()

        composeRule.runOnUiThread {
            val viewModel =
                ViewModelProvider(navController.getBackStackEntry(Routes.GAME))[GameViewModel::class.java]
            val records = GameViewModel::class.java.getDeclaredField("records").apply { isAccessible = true }
            assertSame(composeRule.activity.appGraph().records, records.get(viewModel))
        }
    }

    private fun settle() {
        composeRule.mainClock.advanceTimeBy(OPENED_MS)
        composeRule.waitForIdle()
    }
}
