package dev.stackfall.nav

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.awaitFullScreen
import dev.stackfall.awaitSystemBars
import dev.stackfall.chooseMode
import dev.stackfall.data.AppGraph
import dev.stackfall.data.GameSettings
import dev.stackfall.data.LifetimeStats
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.game.GameViewModel
import dev.stackfall.isPlayfieldShown
import dev.stackfall.ui.stats.STATS_ROW_TAG
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real time for the DataStore, which works on an IO thread that Compose idling does not wait for. */
private const val TIMEOUT_MS = 10_000L

/** Longer than a double tap. */
private const val HELD_MS = 1_000L

/** More than enough hard drops to stack the spawn columns to the top. */
private const val HARD_DROPS = 60

/** The statistics through the navigation host, with a DataStore in a temporary file, one per test. */
@RunWith(AndroidJUnit4::class)
class StatsWiringTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private object SilentFeedback : GameFeedback {
        override fun apply(settings: GameSettings) = Unit
        override fun onEvent(event: GameEvent) = Unit
        override fun update(status: GameStatus, resumed: Boolean) = Unit
        override fun release() = Unit
    }

    private val job = Job()
    private lateinit var file: File
    private lateinit var graph: AppGraph
    private lateinit var navController: NavHostController

    @Before
    fun launchApp() {
        // A new file for each test: a file may have only one live DataStore per process.
        file = File(composeRule.activity.cacheDir, "stats-${UUID.randomUUID()}.preferences_pb")
        graph = AppGraph(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            navController = rememberNavController()
            StackfallNavHost(navController, graph, createFeedback = { _: View -> SilentFeedback })
        }
        composeRule.waitForIdle()
    }

    @After
    fun closeStore() {
        runBlocking { withTimeout(TIMEOUT_MS) { job.cancelAndJoin() } }
        file.delete()
    }

    @Test
    fun aFinishedGameIsOnTheStatisticsScreen() {
        play("Marathon")
        finishGame(Routes.GAME)
        val final = snapshot(Routes.GAME)
        composeRule.onNodeWithText("Menu").performClick()
        awaitMenu()

        open("Statistics", Routes.STATS)

        // The all-zero rows can be shown before the game has been written.
        await("the game on the screen") { rows()["Games played"] == "1" }
        val rows = rows()
        assertEquals(final.score.toString(), rows["Total score"])
        assertEquals(final.score.toString(), rows["Best score"])
        assertEquals(final.stats.pieces.toString(), rows["Pieces"])
    }

    @Test
    fun aContinuedGameIsCountedWhole() {
        play("Marathon")
        drop(Routes.GAME, pieces = 3)
        pause()
        quitToMenu()
        continueAndResume()

        finishGame(Routes.GAME_CONTINUE)

        val final = snapshot(Routes.GAME_CONTINUE)
        await("the game in the statistics") { stats().gamesPlayed == 1 }
        assertEquals(final.stats.pieces, stats().totalPieces)
        assertEquals(final.score, stats().totalScore)
        assertEquals(final.elapsedMs, stats().totalPlayMs)
    }

    @Test
    fun aZenGameIsCountedOnlyWhenANewGameReplacesIt() {
        play("Zen")
        drop(Routes.GAME, pieces = 2)
        pause()
        quitToMenu()
        continueAndResume()
        drop(Routes.GAME_CONTINUE, pieces = 4)
        pause()
        val left = snapshot(Routes.GAME_CONTINUE)
        quitToMenu()
        assertEquals(LifetimeStats(), stats())

        play("Marathon")

        await("the Zen game in the statistics") { stats().gamesPlayed == 1 }
        // 2 before the game was continued and 4 after it: the whole game, once.
        assertEquals(6, left.stats.pieces)
        assertEquals(6, stats().totalPieces)
        assertEquals(left.score, stats().totalScore)
        assertEquals(0L, stats().bestScore)
    }

    @Test
    fun aRestartedZenGameIsCountedAndARestartedMarathonIsNot() {
        play("Zen")
        drop(Routes.GAME, pieces = 2)
        pause()
        composeRule.onNodeWithText("Restart").performClick()
        await("the Zen game in the statistics") { stats().gamesPlayed == 1 }
        assertEquals(2, stats().totalPieces)
        await("the new game") { snapshot(Routes.GAME).status == GameStatus.PLAYING }
        pause()
        quitToMenu()

        // The new Zen game has no piece placed, so the Marathon that replaces it does not count it.
        play("Marathon")
        assertEquals(1, stats().gamesPlayed)
        drop(Routes.GAME, pieces = 2)
        pause()
        composeRule.onNodeWithText("Restart").performClick()
        await("the new game") {
            snapshot(Routes.GAME).let { it.status == GameStatus.PLAYING && it.stats.pieces == 0 }
        }
        pause()
        quitToMenu()

        assertEquals(1, stats().gamesPlayed)
        assertEquals(2, stats().totalPieces)
    }

    private fun stats(): LifetimeStats = runBlocking {
        withTimeout(TIMEOUT_MS) {
            // Behind the records made so far, so that none of them is still being written.
            graph.loadSavedGame()
            graph.stats.stats.first()
        }
    }

    private fun rows(): Map<String, String> = rowTexts().associate { (label, value) -> label to value }

    private fun rowTexts(): List<List<String>> =
        composeRule.onAllNodesWithTag(STATS_ROW_TAG).fetchSemanticsNodes().map { node ->
            node.config[SemanticsProperties.Text].map { it.text }
        }

    private fun play(mode: String) {
        composeRule.chooseMode(mode)
        awaitRoute(Routes.GAME)
        awaitGame()
    }

    private fun continueAndResume() {
        await("Continue") { count("Continue") == 1 }
        open("Continue", Routes.GAME_CONTINUE)
        awaitGame()
        composeRule.onNodeWithText("Resume").performClick()
        // The game stays paused while the countdown runs.
        await("a running game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }
    }

    /** Waits for the game and for the full screen, so that the board and the buttons no longer move. */
    private fun awaitGame() {
        await("the playfield") { composeRule.isPlayfieldShown() }
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun drop(route: String, pieces: Int) {
        val game = viewModel(route)
        val before = snapshot(route).stats.pieces
        composeRule.runOnUiThread { repeat(pieces) { game.onInput(Input.HardDrop) } }
        await("the dropped pieces") { snapshot(route).stats.pieces == before + pieces }
    }

    private fun finishGame(route: String) {
        val game = viewModel(route)
        composeRule.runOnUiThread { repeat(HARD_DROPS) { game.onInput(Input.HardDrop) } }
        await("game over") { snapshot(route).status == GameStatus.GAME_OVER }
        await("the game over buttons") { count("Menu") == 1 }
        composeRule.mainClock.advanceTimeBy(HELD_MS)
    }

    private fun pause() {
        composeRule.onNodeWithContentDescription("Pause").performClick()
        await("the pause overlay") { count("Quit to menu") == 1 }
    }

    private fun quitToMenu() {
        composeRule.onNodeWithText("Quit to menu").performClick()
        awaitMenu()
    }

    private fun awaitMenu() {
        awaitRoute(Routes.MENU)
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun open(button: String, route: String) {
        composeRule.onNodeWithText(button).performClick()
        awaitRoute(route)
    }

    /** Waits until [route] is the only visible entry, so that it is resumed and takes taps. */
    private fun awaitRoute(route: String) {
        await("route $route") {
            composeRule.runOnUiThread {
                navController.currentDestination?.route == route &&
                    navController.visibleEntries.value.map { it.destination.route } == listOf(route)
            }
        }
    }

    private fun count(text: String): Int = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** Advances frame by frame until [condition] holds, for at most [TIMEOUT_MS] of real time. */
    private fun await(description: String, condition: () -> Boolean) {
        composeRule.waitUntil(description, TIMEOUT_MS) {
            composeRule.mainClock.advanceTimeByFrame()
            condition()
        }
    }

    private fun viewModel(route: String): GameViewModel =
        composeRule.runOnUiThread {
            ViewModelProvider(navController.getBackStackEntry(route))[GameViewModel::class.java]
        }

    private fun snapshot(route: String): GameSnapshot {
        val game = viewModel(route)
        return composeRule.runOnUiThread { game.state.value }
    }
}
