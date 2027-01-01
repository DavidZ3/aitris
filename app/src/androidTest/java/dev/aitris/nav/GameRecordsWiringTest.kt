package dev.aitris.nav

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.advanceFramesUntil
import dev.aitris.closeAppStore
import dev.aitris.data.AppGraph
import dev.aitris.data.appGraph
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.game.GameViewModel
import dev.aitris.isPlayfieldShown
import dev.aitris.startGameFromMenu
import dev.aitris.ui.scores.SCORE_ROW_TAG
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

/** Real time for the DataStore to write on its IO dispatcher and for the screen to read it back. */
private const val STORE_TIMEOUT_MS = 10_000L

private const val RECORDED_AT = 1_234L

/** The navigation host records games into, and shows the scores of, the [AppGraph] it is given. */
@RunWith(AndroidJUnit4::class)
class GameRecordsWiringTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var file: File
    private lateinit var graph: AppGraph
    private lateinit var navController: NavHostController

    @Before
    fun showApp() {
        // A new file for each run: a file may have only one live DataStore per process.
        file = File(composeRule.activity.cacheDir, "records-${UUID.randomUUID()}.preferences_pb")
        graph = AppGraph(PreferenceDataStoreFactory.create(scope = storeScope) { file }, now = { RECORDED_AT })
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            navController = rememberNavController()
            AiTrisNavHost(navController, graph)
        }
        composeRule.waitForIdle()
    }

    @After
    fun closeStore() {
        composeRule.closeAppStore(graph, storeScope.coroutineContext.job)
        file.delete()
    }

    @Test
    fun aGameFromTheMenuIsOnTheHighScoreTableOfTheGraph() {
        composeRule.startGameFromMenu()
        settle()
        val viewModel = composeRule.runOnUiThread {
            ViewModelProvider(navController.getBackStackEntry(Routes.GAME))[GameViewModel::class.java]
        }
        composeRule.runOnUiThread { repeat(HARD_DROPS) { viewModel.onInput(Input.HardDrop) } }
        composeRule.advanceFramesUntil("game over") {
            composeRule.runOnUiThread { viewModel.state.value.status } == GameStatus.GAME_OVER
        }
        val score = composeRule.runOnUiThread { viewModel.state.value.score }
        settle()

        composeRule.onNodeWithText("Menu").performClick()
        composeRule.advanceFramesUntil("the menu") { !composeRule.isPlayfieldShown() }
        settle()
        composeRule.onNodeWithText("High scores").performClick()
        settle()

        composeRule.waitUntil(STORE_TIMEOUT_MS) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(SCORE_ROW_TAG).assertTextContains(score.toString())
        val stored = runBlocking { withTimeout(STORE_TIMEOUT_MS) { graph.highScores.scores.first() } }
        assertEquals(listOf(score to RECORDED_AT), stored.map { it.score to it.epochMillis })
    }

    @Test
    fun theProcessHasOneAppGraph() {
        composeRule.runOnUiThread {
            assertSame(composeRule.activity.appGraph(), composeRule.activity.applicationContext.appGraph())
        }
    }

    private fun settle() {
        composeRule.mainClock.advanceTimeBy(OPENED_MS)
        composeRule.waitForIdle()
    }
}
