package dev.stackfall.nav

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.MainActivity
import dev.stackfall.awaitFullScreen
import dev.stackfall.data.SavedGameRepository
import dev.stackfall.data.dataStore
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MS = 10_000L

/** A score no new game has, which therefore tells the continued game apart. */
private const val SCORE = 4_321L

/** A continued game survives the recreation of the real activity, in the real app. */
@RunWith(AndroidJUnit4::class)
class ContinueRecreationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val repository by lazy { SavedGameRepository(composeRule.activity.applicationContext.dataStore) }

    @Before
    fun storeAGame() {
        composeRule.mainClock.autoAdvance = false
        val game = Game(GameConfig(seed = 42))
        game.start()
        val saved = game.save().copy(score = SCORE)
        runBlocking { withTimeout(TIMEOUT_MS) { repository.save(saved) } }
    }

    @After
    fun removeTheGame() {
        runBlocking { withTimeout(TIMEOUT_MS) { repository.clear() } }
    }

    @Test
    fun theContinuedGameIsStillThereAfterTheActivityIsRecreated() {
        continueAndAwaitPause()

        composeRule.activityRule.scenario.recreate()

        await("the paused game again") { shows("Resume") && shows("$SCORE") }
    }

    @Test
    fun aRunningGameIsStillThereAndPausedAfterTheActivityIsRecreated() {
        continueAndAwaitPause()
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.onNodeWithText("Resume").performClick()
        // Neither the overlay nor the countdown: the game is PLAYING.
        await("a running game") {
            !shows("Resume") && composeRule.onAllNodesWithTag("countdown").fetchSemanticsNodes().isEmpty()
        }

        composeRule.activityRule.scenario.recreate()

        await("the paused game again") { shows("Resume") && shows("$SCORE") }
    }

    private fun continueAndAwaitPause() {
        await("Continue") { shows("Continue") }
        composeRule.onNodeWithText("Continue").performClick()
        await("the paused game") { shows("Resume") && shows("$SCORE") }
    }

    private fun shows(text: String): Boolean =
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun await(description: String, condition: () -> Boolean) {
        composeRule.waitUntil(description, TIMEOUT_MS) {
            composeRule.mainClock.advanceTimeByFrame()
            condition()
        }
    }
}
