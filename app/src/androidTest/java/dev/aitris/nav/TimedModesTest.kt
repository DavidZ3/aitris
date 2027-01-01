package dev.aitris.nav

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import dev.aitris.RecordingFeedback
import dev.aitris.awaitFullScreen
import dev.aitris.awaitSystemBars
import dev.aitris.chooseMode
import dev.aitris.data.AppGraph
import dev.aitris.data.LifetimeStats
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStats
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.SavedGame
import dev.aitris.game.GameViewModel
import dev.aitris.game.HUD_TIME_TAG
import dev.aitris.isPlayfieldShown
import dev.aitris.ui.hudTimeText
import dev.aitris.ui.scores.SCORE_ROW_TAG
import dev.aitris.ui.timeText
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real time for the DataStore, which works on an IO thread that Compose idling does not wait for. */
private const val TIMEOUT_MS = 10_000L

/** Real time in which a timer that did not stand still would long have moved. */
private const val STILL_MS = 1_000L

/** Longer than the game over overlay keeps its buttons closed. */
private const val BUTTONS_OPEN_MS = 800L

/** Well inside the resume countdown. */
private const val IN_COUNTDOWN_MS = 900L

/** More than enough hard drops to stack the spawn columns to the top. */
private const val HARD_DROPS = 60

/** The time of a saved game that lacks one line. */
private const val SAVED_MS = 61_230L

private const val OVERLAY_TAG = "gameOverOverlay"

/**
 * Sprint and Cheese through the navigation host, with a DataStore in a temporary file, one per test,
 * and a manual frame clock: the timer, a finished and a missed goal, and the tables of times.
 */
@RunWith(AndroidJUnit4::class)
class TimedModesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val job = Job()
    private lateinit var file: File
    private lateinit var graph: AppGraph
    private lateinit var navController: NavHostController

    @Before
    fun createStore() {
        // A new file for each test: a file may have only one live DataStore per process.
        file = File(composeRule.activity.cacheDir, "timed-${UUID.randomUUID()}.preferences_pb")
        graph = AppGraph(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
    }

    @After
    fun closeStore() {
        runBlocking { withTimeout(TIMEOUT_MS) { job.cancelAndJoin() } }
        file.delete()
    }

    private fun showApp() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            navController = rememberNavController()
            AiTrisNavHost(navController, graph, createFeedback = { _: View -> RecordingFeedback() })
        }
        composeRule.waitForIdle()
    }

    @Test
    fun theTimerRunsOnlyWhilePlayingAndRestartStartsASprintAgain() {
        showApp()
        playSprint()
        assertTimedHud(left = 40)
        val first = shownTime()

        await("the timer to run") { snapshot(Routes.GAME).elapsedMs >= 1_500 && shownTime() != first }

        pause()
        val paused = snapshot(Routes.GAME).elapsedMs
        assertEquals(hudTimeText(paused), shownTime())
        passTime()
        assertEquals("the time while paused", hudTimeText(paused), shownTime())

        composeRule.onNodeWithText("Resume").performClick()
        composeRule.mainClock.advanceTimeBy(IN_COUNTDOWN_MS)
        composeRule.waitForIdle()
        assertEquals(GameStatus.PAUSED, snapshot(Routes.GAME).status)
        assertEquals("the time while counting down", hudTimeText(paused), shownTime())
        await("a running game") { snapshot(Routes.GAME).status == GameStatus.PLAYING }

        pause()
        composeRule.onNodeWithText("Restart").performClick()
        await("the new game") {
            snapshot(Routes.GAME).let { it.status == GameStatus.PLAYING && it.elapsedMs < paused }
        }
        assertEquals(GameMode.SPRINT, snapshot(Routes.GAME).mode)
        assertTimedHud(left = 40)
        pause()
        val restarted = snapshot(Routes.GAME).elapsedMs
        assertTrue("restarted at $restarted, was $paused", restarted < paused - 500)
        assertEquals("the time after Restart", hudTimeText(restarted), shownTime())
    }

    @Test
    fun aFinishedSprintIsTimedRecordedAndListed() {
        val saved = oneLineShort()
        runBlocking { withTimeout(TIMEOUT_MS) { graph.records.onPaused(saved) } }
        showApp()

        await("Continue") { count("Continue") == 1 }
        composeRule.onNodeWithText("Continue").performClick()
        awaitRoute(Routes.GAME_CONTINUE)
        awaitGame()
        assertEquals("the time goes on where it stopped", hudTimeText(SAVED_MS), shownTime())
        assertEquals("LEFT", 1, count("LEFT"))
        assertEquals("one line left at once", 1, count("1"))

        composeRule.onNodeWithText("Resume").performClick()
        await("a running game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }
        val game = viewModel(Routes.GAME_CONTINUE)
        composeRule.runOnUiThread { game.onInput(Input.HardDrop) }
        await("the goal") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.GAME_OVER }

        val final = snapshot(Routes.GAME_CONTINUE)
        assertEquals(GameOverReason.GOAL_REACHED, final.gameOverReason)
        assertTrue("lines ${final.lines}", final.lines >= 40)
        assertTrue("elapsed ${final.elapsedMs}", final.elapsedMs >= SAVED_MS)
        await("the place") { inOverlay("New best time!") == 1 }
        assertEquals(1, inOverlay("Sprint complete"))
        assertEquals(1, inOverlay(timeText(final.elapsedMs)))
        passTime()
        assertEquals("the time after the game", hudTimeText(final.elapsedMs), shownTime())

        leaveResult()
        passTime()
        assertEquals("a finished game is not offered", 0, count("Continue"))
        assertNull(runBlocking { withTimeout(TIMEOUT_MS) { graph.loadSavedGame() } })
        assertCountedInStatistics(final)

        openScores()
        composeRule.onNodeWithText("Sprint").performClick()
        await("the row") { rows() == 1 }
        composeRule.onNodeWithTag(SCORE_ROW_TAG).assertTextContains(timeText(final.elapsedMs))

        composeRule.onNodeWithText("Marathon").performClick()
        await("the Marathon table") { count("No scores yet") == 1 }
        assertEquals(0, rows())
    }

    @Test
    fun aCheeseGameShowsTheTimeAndTheJunkThatIsLeftAndHasNoTimeAfterATopOut() {
        showApp()
        play("Cheese 100", GameMode.CHEESE)
        assertTimedHud(left = 100)
        val game = viewModel(Routes.GAME)

        composeRule.runOnUiThread { repeat(HARD_DROPS) { game.onInput(Input.HardDrop) } }
        await("game over") { snapshot(Routes.GAME).status == GameStatus.GAME_OVER }

        await("the result") { inOverlay("Goal not reached") == 1 }
        val final = snapshot(Routes.GAME)
        assertEquals(1, inOverlay("${final.linesLeft} left"))
        leaveResult()
        assertCountedInStatistics(final)
        openScores()
        composeRule.onNodeWithText("Cheese").performClick()
        await("the empty table") { count("No times yet") == 1 }
        assertEquals(0, rows())
    }

    @Test
    fun aFinishedCheeseGameIsTimedRecordedAndListedApartFromTheSprints() {
        runBlocking { withTimeout(TIMEOUT_MS) { graph.records.onPaused(oneJunkRowLeft()) } }
        showApp()
        await("Continue") { count("Continue") == 1 }
        composeRule.onNodeWithText("Continue").performClick()
        awaitRoute(Routes.GAME_CONTINUE)
        awaitGame()
        assertEquals("the time goes on where it stopped", hudTimeText(SAVED_MS), shownTime())
        assertEquals("one junk row left", 1, count("1"))

        composeRule.onNodeWithText("Resume").performClick()
        await("a running game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }
        val game = viewModel(Routes.GAME_CONTINUE)
        composeRule.runOnUiThread {
            game.onInput(Input.RotateCw)
            game.onInput(Input.HardDrop)
        }
        await("the goal") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.GAME_OVER }

        val final = snapshot(Routes.GAME_CONTINUE)
        assertEquals(GameOverReason.GOAL_REACHED, final.gameOverReason)
        await("the place") { inOverlay("New best time!") == 1 }
        assertEquals(1, inOverlay("Cheese complete"))
        assertEquals(1, inOverlay(timeText(final.elapsedMs)))
        assertEquals(1, inOverlay("474 pieces"))

        leaveResult()
        assertCountedInStatistics(final)
        openScores()
        composeRule.onNodeWithText("Cheese").performClick()
        await("the row") { rows() == 1 }
        composeRule.onNodeWithTag(SCORE_ROW_TAG).assertTextContains(timeText(final.elapsedMs))
        composeRule.onNodeWithTag(SCORE_ROW_TAG).assertTextContains("474 pieces")

        composeRule.onNodeWithText("Sprint").performClick()
        await("the Sprint table") { count("No times yet") == 1 }
        assertEquals(0, rows())
    }

    @Test
    fun aSprintThatTopsOutHasNoTime() {
        showApp()
        playSprint()
        val game = viewModel(Routes.GAME)

        composeRule.runOnUiThread { repeat(HARD_DROPS) { game.onInput(Input.HardDrop) } }
        await("game over") { snapshot(Routes.GAME).status == GameStatus.GAME_OVER }

        await("the result") { inOverlay("Goal not reached") == 1 }
        val final = snapshot(Routes.GAME)
        leaveResult()
        assertCountedInStatistics(final)
        openScores()
        composeRule.onNodeWithText("Sprint").performClick()
        await("the empty table") { count("No times yet") == 1 }
        assertEquals(0, rows())
    }

    /** The one game of the test is in the statistics, with the numbers of its last snapshot. */
    private fun assertCountedInStatistics(final: GameSnapshot) {
        await("the game in the statistics") { statistics().gamesPlayed == 1 }
        val expected = LifetimeStats(
            gamesPlayed = 1,
            totalScore = final.score,
            bestScore = final.score,
            totalLines = final.lines,
            singles = final.stats.singles,
            doubles = final.stats.doubles,
            triples = final.stats.triples,
            quads = final.stats.quads,
            totalPieces = final.stats.pieces,
            totalPlayMs = final.elapsedMs,
        )
        assertEquals(expected, statistics())
    }

    private fun statistics(): LifetimeStats = runBlocking { withTimeout(TIMEOUT_MS) { graph.stats.stats.first() } }

    /** A paused Sprint with 39 lines. Seed 42 deals an I first, which fills the gap where it spawns. */
    private fun oneLineShort(): SavedGame {
        val game = Game(GameConfig(seed = 42, mode = GameMode.SPRINT))
        game.start()
        game.pause()
        val board = List(39) { ".........." }.plus("###....###").joinToString("\n")
        return game.save().copy(lines = 39, elapsedMs = SAVED_MS, boardText = board)
    }

    /** A paused Cheese game with 99 rows cleared. An upright I, which seed 42 deals first, fits the last hole. */
    private fun oneJunkRowLeft(): SavedGame {
        val game = Game(GameConfig(seed = 42, mode = GameMode.CHEESE))
        game.start()
        game.pause()
        val saved = game.save()
        return saved.copy(
            elapsedMs = SAVED_MS,
            boardText = List(39) { ".........." }.plus("XXXXX.XXXX").joinToString("\n"),
            junk = checkNotNull(saved.junk).copy(cleared = 99),
            stats = GameStats(pieces = 473),
        )
    }

    private fun playSprint() = play("Sprint 40", GameMode.SPRINT)

    private fun play(label: String, mode: GameMode) {
        composeRule.chooseMode(label)
        awaitRoute(Routes.GAME)
        awaitGame()
        assertEquals(mode, snapshot(Routes.GAME).mode)
    }

    private fun assertTimedHud(left: Int) {
        assertEquals("TIME", 1, count("TIME"))
        assertEquals("LEVEL", 0, count("LEVEL"))
        assertEquals("LEFT", 1, count("LEFT"))
        assertEquals("LINES", 0, count("LINES"))
        assertEquals("lines left", 1, count("$left"))
    }

    private fun shownTime(): String =
        composeRule.onNodeWithTag(HUD_TIME_TAG).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString("") { it.text }

    private fun inOverlay(text: String): Int =
        composeRule.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag(OVERLAY_TAG))).fetchSemanticsNodes().size

    /** Waits for the game and for the full screen, so that the board and the buttons no longer move. */
    private fun awaitGame() {
        await("the playfield") { composeRule.isPlayfieldShown() }
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun pause() {
        composeRule.onNodeWithContentDescription("Pause").performClick()
        await("the pause overlay") { count("Quit to menu") == 1 }
        // The number follows the last snapshot one frame later.
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    private fun leaveResult() {
        composeRule.mainClock.advanceTimeBy(BUTTONS_OPEN_MS)
        composeRule.onNodeWithText("Menu").performClick()
        awaitRoute(Routes.MENU)
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun openScores() {
        composeRule.onNodeWithText("High scores").performClick()
        awaitRoute(Routes.SCORES)
    }

    private fun rows(): Int = composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().size

    private fun count(text: String): Int = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** Waits until [route] is the only visible entry, so that it is resumed and takes taps. */
    private fun awaitRoute(route: String) {
        await("route $route") {
            composeRule.runOnUiThread {
                navController.currentDestination?.route == route &&
                    navController.visibleEntries.value.map { it.destination.route } == listOf(route)
            }
        }
    }

    /** Lets [STILL_MS] of real time pass, with frames. */
    private fun passTime() {
        val until = System.currentTimeMillis() + STILL_MS
        await("time to pass") { System.currentTimeMillis() >= until }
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
