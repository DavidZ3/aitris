package dev.stackfall.nav

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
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
import dev.stackfall.data.DailyScore
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.game.HUD_TIME_TAG
import dev.stackfall.game.GameViewModel
import dev.stackfall.isPlayfieldShown
import dev.stackfall.ui.scores.SCORE_ROW_TAG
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

/** Longer than the double tap timeout and than the time the game over buttons stay closed. */
private const val SETTLE_MS = 1_000L

/** More than enough hard drops to stack the spawn columns to the top. */
private const val HARD_DROPS = 60

private const val DAILY = "Daily challenge"

/** More than a game of [HARD_DROPS] hard drops can score. */
private const val UNBEATABLE = 20_000_000L

/** 29 December 2026, the day the daily game starts on, and the day after. Neither is read from the device. */
private const val DAY = 20816L
private const val NEXT_DAY = 20817L

/**
 * The daily challenge through the navigation host, with a clock the test turns past midnight, a
 * DataStore in a temporary file and a manual frame clock. See APP.md section 11.
 */
@RunWith(AndroidJUnit4::class)
class DailyTest {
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

    @Volatile
    private var today = DAY

    @Before
    fun showApp() {
        // A new file for each test: a file may have only one live DataStore per process.
        file = File(composeRule.activity.cacheDir, "daily-${UUID.randomUUID()}.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        graph = AppGraph(store, today = { today })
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
    fun theDayOfTheMenuIsPlayedAndPlayAgainAfterMidnightReplaysIt() {
        playDaily()
        assertPlaysTheOrderOfTheDay(Routes.GAME)
        // The HUD of a Marathon: the level, and no time.
        assertEquals(1, count("LEVEL"))
        composeRule.onNodeWithTag(HUD_TIME_TAG).assertDoesNotExist()
        dropToGameOver(Routes.GAME)
        val score = snapshot(Routes.GAME).score
        awaitText("New best today!")
        assertEquals(listOf(DAY to score), stored { graph.dailyScores.scores.first() }.map { it.epochDay to it.score })
        // Out of reach, so that the next game is certainly no new best.
        stored { graph.dailyScores.submit(DailyScore(DAY, UNBEATABLE, lines = 1, level = 1)) }

        today = NEXT_DAY
        passButtonDelay()
        composeRule.onNodeWithText("Play again").performClick()
        await("the new game") { snapshot(Routes.GAME).status == GameStatus.PLAYING }

        assertPlaysTheOrderOfTheDay(Routes.GAME)
        dropToGameOver(Routes.GAME)
        awaitText("Best that day: $UNBEATABLE")
        assertEquals(listOf(DAY), stored { graph.dailyScores.scores.first() }.map { it.epochDay })
        assertEquals(emptyList<Any>(), stored { graph.highScores.scores.first() })
    }

    @Test
    fun aContinuedAndRestartedGameStaysOnItsDayAfterMidnight() {
        playDaily()
        composeRule.onNodeWithContentDescription("Pause").performClick()
        await("the pause overlay") { count("Quit to menu") == 1 }
        composeRule.onNodeWithText("Quit to menu").performClick()
        awaitMenu()
        today = NEXT_DAY

        await("Continue") { count("Continue") == 1 }
        composeRule.onNodeWithText("Continue").performClick()
        awaitRoute(Routes.GAME_CONTINUE)
        awaitGame()
        assertPlaysTheOrderOfTheDay(Routes.GAME_CONTINUE)
        composeRule.onNodeWithText("Restart").performClick()
        await("the new game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }

        assertPlaysTheOrderOfTheDay(Routes.GAME_CONTINUE)
        dropToGameOver(Routes.GAME_CONTINUE)
        awaitText("New best for that day!")
        assertEquals(listOf(DAY), stored { graph.dailyScores.scores.first() }.map { it.epochDay })
    }

    @Test
    fun thePickerShowsTheBestOfTheDayOnWhichItIsOpened() {
        openPicker()
        awaitText("Not played yet")
        composeRule.onNodeWithText(DAILY).performClick()
        awaitRoute(Routes.GAME)
        awaitGame()
        dropToGameOver(Routes.GAME)
        val score = snapshot(Routes.GAME).score
        awaitText("New best today!")
        passButtonDelay()
        composeRule.onNodeWithText("Menu").performClick()
        awaitMenu()

        openPicker()
        awaitText("Best today: $score")
        closePicker()
        today = NEXT_DAY
        openPicker()
        awaitText("Not played yet")
        closePicker()

        composeRule.onNodeWithText("High scores").performClick()
        awaitRoute(Routes.SCORES)
        listOf("Marathon", "Sprint", "Daily").forEach { assertEquals("tab $it", 1, count(it)) }
        composeRule.onNodeWithText("Daily").performClick()
        await("the daily row") { composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().size == 1 }
        assertEquals(1, count("2026-12-29"))
        assertEquals(1, count(score.toString()))
    }

    private fun assertPlaysTheOrderOfTheDay(route: String) {
        val expected = Game(GameConfig(seed = DAY, mode = GameMode.DAILY)).start().snapshot
        val actual = snapshot(route)
        assertEquals(GameMode.DAILY, actual.mode)
        assertEquals("no piece locked yet", 0, actual.stats.pieces)
        assertEquals(expected.active?.type, actual.active?.type)
        assertEquals(expected.next, actual.next)
    }

    private fun playDaily() {
        composeRule.chooseMode(DAILY)
        awaitRoute(Routes.GAME)
        awaitGame()
    }

    private fun openPicker() {
        composeRule.onNodeWithText("Play").performClick()
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    private fun closePicker() {
        composeRule.onNodeWithText("Back").performClick()
        await("the picker closed") { count(DAILY) == 0 }
    }

    /** Waits for the game and for the full screen, so that the board and the buttons no longer move. */
    private fun awaitGame() {
        await("the playfield") { composeRule.isPlayfieldShown() }
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun awaitMenu() {
        awaitRoute(Routes.MENU)
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun dropToGameOver(route: String) {
        val game = viewModel(route)
        composeRule.runOnUiThread { repeat(HARD_DROPS) { game.onInput(Input.HardDrop) } }
        await("game over") { snapshot(route).status == GameStatus.GAME_OVER }
    }

    private fun passButtonDelay() {
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    private fun awaitText(text: String) {
        await(text) { count(text) == 1 }
    }

    private fun count(text: String): Int = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun <T> stored(read: suspend () -> T): T = runBlocking { withTimeout(TIMEOUT_MS) { read() } }

    /** Waits until [route] is the only visible entry, so that it is resumed and takes taps. */
    private fun awaitRoute(route: String) {
        await("route $route") {
            composeRule.runOnUiThread {
                navController.currentDestination?.route == route &&
                    navController.visibleEntries.value.map { it.destination.route } == listOf(route)
            }
        }
    }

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
