package dev.aitris.nav

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.RecordingFeedback
import dev.aitris.awaitFullScreen
import dev.aitris.awaitSystemBars
import dev.aitris.chooseMode
import dev.aitris.closeAppStore
import dev.aitris.data.AppGraph
import dev.aitris.data.SavedGameRepository
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.SavedGame
import dev.aitris.game.GameViewModel
import dev.aitris.isPlayfieldShown
import dev.aitris.ui.scores.SCORE_ROW_TAG
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real time for the DataStore, which works on an IO thread that Compose idling does not wait for. */
private const val TIMEOUT_MS = 10_000L

/** Real time in which something that is not held back would long have arrived. */
private const val HELD_MS = 1_000L

/** More than enough hard drops to stack the spawn columns to the top. */
private const val HARD_DROPS = 60

/** Part of the way through the fade from one screen to the next, which takes 700 ms. */
private const val INTO_THE_FADE_MS = 100L

/**
 * Pausing, quitting and continuing a game through the navigation host, with a saved game store in a
 * temporary file and a manual frame clock. The activity's saved state and its ViewModels are held by
 * the test, so that it can recreate the screen with or without the death of the process.
 */
@RunWith(AndroidJUnit4::class)
class ContinueTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** A DataStore whose reads and writes can be held back. */
    private class GatedStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        var readGate = CompletableDeferred(Unit)
        var writeGate = CompletableDeferred(Unit)
        var heldWrites = 0
        var writes = 0

        override val data: Flow<Preferences> = flow {
            readGate.await()
            emitAll(delegate.data)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            writes++
            if (!writeGate.isCompleted) heldWrites++
            writeGate.await()
            return delegate.updateData(transform)
        }
    }

    /** What outlives a recreated activity, but not its process. */
    private class Models : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    private class NoViewModelYet : RuntimeException()

    private val job = Job()
    private lateinit var file: File
    private lateinit var store: GatedStore
    private lateinit var graph: AppGraph
    private lateinit var navController: NavHostController

    private var shown by mutableStateOf(true)
    private var composed = false
    private var savedState = SaveableStateRegistry(restoredValues = null) { true }
    private var models = Models()

    private fun createStore() {
        // A new file for each test: a file may have only one live DataStore per process.
        file = File(composeRule.activity.cacheDir, "continue-${UUID.randomUUID()}.preferences_pb")
        store = GatedStore(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
        graph = AppGraph(store)
    }

    private fun showApp() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            if (shown) {
                val registry = remember { savedState }
                val owner = remember { models }
                DisposableEffect(Unit) {
                    composed = true
                    onDispose { composed = false }
                }
                CompositionLocalProvider(
                    LocalSaveableStateRegistry provides registry,
                    LocalViewModelStoreOwner provides owner,
                ) {
                    navController = rememberNavController()
                    AiTrisNavHost(navController, graph, createFeedback = { _: View -> RecordingFeedback() })
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun launchApp() {
        createStore()
        showApp()
    }

    @After
    fun closeStore() {
        composeRule.closeAppStore(graph, job, models.viewModelStore) {
            store.readGate.complete(Unit)
            store.writeGate.complete(Unit)
        }
        file.delete()
    }

    @Test
    fun aQuitGameIsContinuedPausedWithTheSameBoardAndScore() {
        launchApp()
        play()
        dropOnce()
        pause()
        val before = snapshot(Routes.GAME)
        quitToMenu()

        continueFromMenu()

        assertEquals(before, snapshot(Routes.GAME_CONTINUE))
        assertEquals(GameStatus.PAUSED, before.status)
        composeRule.onNodeWithText("Resume").assertExists()
        composeRule.onNodeWithText(before.score.toString()).assertExists()
    }

    @Test
    fun aContinuedGameThatEndsIsInTheHighScoresAndCannotBeContinuedAgain() {
        launchApp()
        playAndQuit()
        continueFromMenu()
        composeRule.onNodeWithText("Resume").performClick()
        // The game stays paused while the countdown runs.
        await("a running game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }

        finishGame(Routes.GAME_CONTINUE)
        val score = snapshot(Routes.GAME_CONTINUE).score
        composeRule.onNodeWithText("Menu").performClick()
        awaitMenu()

        assertNoContinueAfterAWhile()
        assertNull(stored())
        open("High scores", Routes.SCORES)
        await("a score row") { composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(SCORE_ROW_TAG).assertTextContains(score.toString())
    }

    @Test
    fun playFromTheMenuRemovesTheSavedGame() {
        launchApp()
        playAndQuit()
        assertNotNull(stored())

        play()

        // The new game has not been paused, so nothing of it is stored yet.
        await("the saved game gone") { stored() == null }
        assertEquals(GameStatus.PLAYING, snapshot(Routes.GAME).status)
    }

    @Test
    fun restartRemovesTheSavedGame() {
        launchApp()
        play()
        pause()
        await("the saved game") { stored() != null }

        composeRule.onNodeWithText("Restart").performClick()

        await("the saved game gone") { stored() == null }
    }

    @Test
    fun restartTappedWhileAQuitGameFadesOutKeepsTheSavedGame() {
        launchApp()
        val quit = playAndStartToQuit()

        composeRule.onNodeWithText("Restart").performClick()

        assertQuitGameKept(quit)
    }

    @Test
    fun resumeTappedWhileAQuitGameFadesOutStartsNoCountdown() {
        launchApp()
        val quit = playAndStartToQuit()

        composeRule.onNodeWithText("Resume").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        // The countdown would take the overlay away.
        composeRule.onNodeWithText("Resume").assertExists()
        assertQuitGameKept(quit)
    }

    @Test
    fun quitTappedAgainWhileAQuitGameFadesOutLeavesOnce() {
        launchApp()
        val quit = playAndStartToQuit()

        composeRule.onNodeWithText("Quit to menu").performClick()

        assertQuitGameKept(quit)
    }

    @Test
    fun playAgainTappedWhileAFinishedGameFadesOutStartsNoGame() {
        launchApp()
        play()
        finishGame(Routes.GAME)
        val game = viewModel(Routes.GAME)
        composeRule.onNodeWithText("Menu").performClick()
        composeRule.mainClock.advanceTimeBy(INTO_THE_FADE_MS)

        composeRule.onNodeWithText("Play again").performClick()

        awaitMenu()
        assertEquals(GameStatus.GAME_OVER, composeRule.runOnUiThread { game.state.value.status })
        assertNoContinueAfterAWhile()
        assertNull(stored())
    }

    @Test
    fun resumeTappedWhileAContinuedGameFadesInStartsTheCountdown() {
        continueAndStopInTheFadeIn()

        composeRule.onNodeWithText("Resume").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        // The countdown takes the overlay away.
        assertEquals(0, count("Resume"))
        await("a running game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }
    }

    @Test
    fun restartTappedWhileAContinuedGameFadesInStartsANewGame() {
        continueAndStopInTheFadeIn()

        composeRule.onNodeWithText("Restart").performClick()

        await("the saved game gone") { stored() == null }
        assertEquals(GameStatus.PLAYING, snapshot(Routes.GAME_CONTINUE).status)
    }

    @Test
    fun restartTappedWhileAGameLeftByBackFadesOutKeepsTheSavedGame() {
        launchApp()
        val quit = playAndStartToQuit {
            composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        }

        composeRule.onNodeWithText("Restart").performClick()

        assertQuitGameKept(quit)
    }

    @Test
    fun theMenuOffersNoContinueUntilTheStoreHasAnswered() {
        createStore()
        seed()
        store.readGate = CompletableDeferred()
        showApp()

        assertNoContinueAfterAWhile()
        val before = otherMenuBounds()

        store.readGate.complete(Unit)
        awaitContinue()
        assertEquals("nothing else on the menu should move", before, otherMenuBounds())
        val continueButton = composeRule.onNodeWithText("Continue").fetchSemanticsNode().boundsInRoot
        val playButton = composeRule.onNodeWithText("Play").fetchSemanticsNode().boundsInRoot
        assertTrue("Continue should stand above Play", continueButton.bottom <= playButton.top)
    }

    @Test
    fun aDoubleTapOnContinueOpensOneGame() {
        createStore()
        seed()
        showApp()
        awaitContinue()

        composeRule.onNodeWithText("Continue").performClick()
        composeRule.onNodeWithText("Continue").performClick()

        awaitRoute(Routes.GAME_CONTINUE)
        assertEquals(
            "one game entry should lie on the menu",
            Routes.MENU,
            composeRule.runOnUiThread { navController.previousBackStackEntry?.destination?.route },
        )
    }

    @Test
    fun continueShowsNoGameUntilTheSavedGameHasLoaded() {
        createStore()
        val saved = seed()
        showApp()
        awaitContinue()
        // A record that is still being written holds the load back, but not the settings.
        store.writeGate = CompletableDeferred()
        CoroutineScope(Dispatchers.Default + job).launch { graph.records.onPaused(saved) }
        await("the held write") { store.heldWrites == 1 }

        open("Continue", Routes.GAME_CONTINUE)
        passTime()

        assertFalse("a playfield before the saved game", composeRule.isPlayfieldShown())
        assertFalse("a game before the saved game", hasGameViewModel(Routes.GAME_CONTINUE))

        store.writeGate.complete(Unit)
        await("the playfield") { composeRule.isPlayfieldShown() }
        assertEquals(Game.restore(saved).snapshot(), snapshot(Routes.GAME_CONTINUE))
    }

    @Test
    fun theContinueRouteWithNothingStoredStartsANewGame() {
        launchApp()

        composeRule.runOnUiThread { navController.navigate(Routes.GAME_CONTINUE) }
        await("the playfield") { composeRule.isPlayfieldShown() }

        await("a running game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }
    }

    @Test
    fun recreatingTheScreenKeepsTheRunningGame() {
        launchApp()
        play()
        dropOnce()
        val game = viewModel(Routes.GAME)

        recreate(processDies = false)

        await("the playfield") { composeRule.isPlayfieldShown() }
        assertEquals(Routes.GAME, currentRoute())
        assertSame(game, viewModel(Routes.GAME))
        assertEquals(GameStatus.PLAYING, snapshot(Routes.GAME).status)
    }

    @Test
    fun recreatingTheScreenKeepsTheContinuedGame() {
        launchApp()
        playAndQuit()
        continueFromMenu()
        val game = viewModel(Routes.GAME_CONTINUE)

        recreate(processDies = false)

        await("the playfield") { composeRule.isPlayfieldShown() }
        assertEquals(Routes.GAME_CONTINUE, currentRoute())
        assertSame(game, viewModel(Routes.GAME_CONTINUE))
    }

    @Test
    fun afterTheProcessDiedInAPausedGameTheMenuOffersItAndNothingHasStarted() {
        launchApp()
        play()
        dropOnce()
        pause()
        val before = snapshot(Routes.GAME)
        await("the saved game") { stored() != null }
        val saved = stored()

        recreate(processDies = true)

        awaitMenu()
        awaitContinue()
        passTime()
        assertFalse(composeRule.isPlayfieldShown())
        assertEquals(saved, stored())
        continueFromMenu()
        assertEquals(before, snapshot(Routes.GAME_CONTINUE))
    }

    @Test
    fun afterTheProcessDiedInAContinuedGameTheMenuOffersIt() {
        launchApp()
        playAndQuit()
        continueFromMenu()
        val saved = stored()

        recreate(processDies = true)

        awaitMenu()
        awaitContinue()
        assertFalse(composeRule.isPlayfieldShown())
        assertEquals(saved, stored())
    }

    @Test
    fun afterTheProcessDiedOnTheGameOverScreenTheMenuComesBackWithoutAGame() {
        launchApp()
        play()
        finishGame(Routes.GAME)

        recreate(processDies = true)

        awaitMenu()
        assertNoContinueAfterAWhile()
        assertFalse(composeRule.isPlayfieldShown())
    }

    /**
     * Saves the screen's state, takes the screen down and builds it again, as a recreated activity
     * does. When [processDies], the ViewModels are lost too.
     */
    private fun recreate(processDies: Boolean) {
        composeRule.runOnUiThread {
            val values = savedState.performSave()
            savedState = SaveableStateRegistry(values) { true }
            if (processDies) models = Models()
            shown = false
        }
        await("the screen gone") { !composed }
        composeRule.runOnUiThread { shown = true }
        await("the screen back") { composed }
    }

    /** Stores a game with one dropped piece, as if an earlier run had left it. */
    private fun seed(): SavedGame {
        val game = Game(GameConfig(seed = 42))
        game.start()
        game.tick(16, listOf(Input.HardDrop))
        val saved = game.save()
        runBlocking { withTimeout(TIMEOUT_MS) { SavedGameRepository(store).save(saved) } }
        return saved
    }

    private fun stored(): SavedGame? = runBlocking { withTimeout(TIMEOUT_MS) { graph.loadSavedGame() } }

    /**
     * Taps "Play" and waits for the game, which appears once its settings have loaded, and for the
     * full screen, so that the board and the buttons no longer move.
     */
    private fun play() {
        composeRule.chooseMode()
        awaitRoute(Routes.GAME)
        awaitGame()
    }

    private fun continueFromMenu() {
        awaitContinue()
        open("Continue", Routes.GAME_CONTINUE)
        awaitGame()
    }

    private fun awaitGame() {
        await("the playfield") { composeRule.isPlayfieldShown() }
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun playAndQuit() {
        play()
        dropOnce()
        pause()
        quitToMenu()
    }

    /** A game on its way to the menu, and what it looked like and had stored when it was quit. */
    private class QuitGame(val game: GameViewModel, val snapshot: GameSnapshot, val saved: SavedGame, val writes: Int)

    /**
     * Plays, pauses and leaves by [leave], by default "Quit to menu", and returns while the pause screen
     * is still fading out.
     * [QuitGame.writes] counts the writes to the store before the pause.
     */
    private fun playAndStartToQuit(
        leave: () -> Unit = { composeRule.onNodeWithText("Quit to menu").performClick() },
    ): QuitGame {
        play()
        dropOnce()
        val writes = store.writes
        pause()
        await("the saved game") { stored() != null }
        // The back stack entry can no longer be asked for once it is left.
        val game = viewModel(Routes.GAME)
        val quit = QuitGame(game, snapshot(Routes.GAME), stored()!!, writes)
        leave()
        composeRule.mainClock.advanceTimeBy(INTO_THE_FADE_MS)
        assertEquals(Routes.MENU, currentRoute())
        return quit
    }

    /**
     * The menu is reached, the game was stored once and is as it was, and "Continue" shows it. A
     * record that a tap had made would have had [HELD_MS] to arrive.
     */
    private fun assertQuitGameKept(quit: QuitGame) {
        awaitMenu()
        passTime()
        assertEquals(quit.saved, stored())
        assertEquals("the game should be stored exactly once", quit.writes + 1, store.writes)
        assertEquals(quit.snapshot, composeRule.runOnUiThread { quit.game.state.value })
        continueFromMenu()
        assertEquals(quit.snapshot, snapshot(Routes.GAME_CONTINUE))
    }
    /** Continues a stored game and returns when its pause screen shows but is still fading in. */
    private fun continueAndStopInTheFadeIn() {
        createStore()
        seed()
        showApp()
        awaitContinue()
        composeRule.onNodeWithText("Continue").performClick()
        await("the pause overlay") { count("Resume") == 1 }
        assertEquals(
            "the screen should still be fading in",
            Lifecycle.State.STARTED,
            composeRule.runOnUiThread {
                navController.getBackStackEntry(Routes.GAME_CONTINUE).lifecycle.currentState
            },
        )
    }


    private fun dropOnce() {
        val route = currentRoute()!!
        composeRule.runOnUiThread { viewModel(route).onInput(Input.HardDrop) }
        await("the dropped piece") { snapshot(route).score > 0 }
    }

    private fun pause() {
        composeRule.onNodeWithContentDescription("Pause").performClick()
        await("the pause overlay") { count("Quit to menu") == 1 }
    }

    private fun quitToMenu() {
        composeRule.onNodeWithText("Quit to menu").performClick()
        awaitMenu()
    }

    private fun finishGame(route: String) {
        val game = viewModel(route)
        composeRule.runOnUiThread { repeat(HARD_DROPS) { game.onInput(Input.HardDrop) } }
        await("game over") { snapshot(route).status == GameStatus.GAME_OVER }
        await("the game over buttons") { count("Menu") == 1 }
        // Longer than a double tap, like a player reading the result.
        composeRule.mainClock.advanceTimeBy(HELD_MS)
    }

    private fun awaitMenu() {
        awaitRoute(Routes.MENU)
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun awaitContinue() {
        await("Continue") { count("Continue") == 1 }
    }

    private fun assertNoContinueAfterAWhile() {
        passTime()
        assertEquals(0, count("Continue"))
    }

    /** Where the title and the buttons other than "Continue" are. */
    private fun otherMenuBounds(): List<Rect> = listOf("AiTris", "Play", "High scores", "Statistics", "Settings").map {
        composeRule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot
    }

    /** Lets [HELD_MS] of real time pass, with frames. */
    private fun passTime() {
        val until = System.currentTimeMillis() + HELD_MS
        await("time to pass") { System.currentTimeMillis() >= until }
    }

    private fun count(text: String): Int = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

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

    private fun currentRoute(): String? = composeRule.runOnUiThread { navController.currentDestination?.route }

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

    /** Whether the destination of [route] holds a [GameViewModel]. Asking does not create one. */
    private fun hasGameViewModel(route: String): Boolean = composeRule.runOnUiThread {
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
                throw NoViewModelYet()
        }
        val provider = ViewModelProvider(navController.getBackStackEntry(route).viewModelStore, factory)
        try {
            provider[GameViewModel::class.java]
            true
        } catch (expected: NoViewModelYet) {
            false
        }
    }
}
