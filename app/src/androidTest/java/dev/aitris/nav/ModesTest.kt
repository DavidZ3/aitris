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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.PLAYFIELD_TAG
import dev.aitris.RecordingFeedback
import dev.aitris.advanceFramesUntilPlayfield
import dev.aitris.awaitFullScreen
import dev.aitris.awaitSystemBars
import dev.aitris.chooseMode
import dev.aitris.closeAppStore
import dev.aitris.data.AppGraph
import dev.aitris.data.SavedGameRepository
import dev.aitris.data.SettingsRepository
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.SavedGame
import dev.aitris.game.GameViewModel
import dev.aitris.isPlayfieldShown
import dev.aitris.ui.menu.LEVEL_GROUP_TAG
import dev.aitris.ui.menu.MODE_PICKER_TAG
import dev.aitris.ui.theme.DuskPalette
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real time for the DataStore, which works on an IO thread that Compose idling does not wait for. */
private const val TIMEOUT_MS = 10_000L

/** Real time in which something that is not held back would long have arrived. */
private const val HELD_MS = 1_000L

/** Longer than the double tap timeout. */
private const val AFTER_DOUBLE_TAP_MS = 500L

/** A hold with repeats at 400, 500 and 600 ms: three levels. */
private const val HOLD_MS = 650L

/** Longer than the result of a game keeps its buttons closed. */
private const val RESULT_CLOSED_MS = 1_000L

/** Well inside the screen transition. */
private const val IN_TRANSITION_MS = 100L

/** One step of an 8 bit color channel, and a little for rounding. */
private const val COLOR_TOLERANCE = 1.5f / 255f

/** The corner radius of the level's frame. */
private val GROUP_CORNER = 28.dp

/** The border of the frame, and a little for its smoothed edge. */
private val GROUP_BORDER = 2.dp

/** The title and four buttons cover far more than this, also without what the picker draws over them. */
private const val MIN_CHECKED_PIXELS = 100_000

/** More than enough hard drops to stack the spawn columns to the top. */
private const val HARD_DROPS = 60

/** A paused daily game, byte for byte as the version before #256 wrote it. */
private val OLD_DAILY_GAME = """{"config":{"seed":20819,"startLevel":1,"dasMs":170,"arrMs":50,""" +
    """"lockDelayMs":500,"maxLockResets":15,"softDropFactor":20,"previewSize":5,"mode":"DAILY"},""" +
    """"boardText":"""" + """..........\n""".repeat(37) + """...IIII...\n...J......\n...JJJ....",""" +
    """"active":{"type":"L","rotation":"SPAWN","x":3,"y":17},"hold":"O","holdAvailable":true,""" +
    """"preview":["Z","T","S","S","J"],"bagRemaining":["I","T","L","Z","O"],"rngState":7681369315911541327,""" +
    """"score":70,"lines":0,"level":1,"combo":-1,"backToBack":false,"elapsedMs":248,""" +
    """"gravityAccumulator":216.0,"lowestY":17,"lockTimerMs":0,"lockResets":0,"stats":{"pieces":2}}"""

/** The daily scores as the version before #256 wrote them. */
private const val OLD_DAILY_SCORES =
    """[{"epochDay":20819,"score":12345,"lines":31,"level":4},{"epochDay":20818,"score":900,"lines":9,"level":1}]"""

/**
 * The mode picker and the modes through the navigation host, with a DataStore in a temporary file,
 * one per test, and a manual frame clock. See APP.md section 11.
 */
@RunWith(AndroidJUnit4::class)
class ModesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** A DataStore that counts its writes and whose reads can be held back. */
    private class GatedStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        var readGate = CompletableDeferred(Unit)

        @Volatile
        var writes = 0

        override val data: Flow<Preferences> = flow {
            readGate.await()
            emitAll(delegate.data)
        }

        /** Holds writes back while it is not completed. */
        var writeGate = CompletableDeferred(Unit)

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            writes++
            writeGate.await()
            return delegate.updateData(transform)
        }
    }

    /** What outlives a recreated activity, but not its process. */
    private class Models : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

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
        file = File(composeRule.activity.cacheDir, "modes-${UUID.randomUUID()}.preferences_pb")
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
    fun aZenGameNeverEnds() {
        launchApp()
        play("Zen")

        dropMany(Routes.GAME)

        assertStillPlaying(Routes.GAME)
        assertEquals(1, snapshot(Routes.GAME).level)
        composeRule.onNodeWithText("Play again").assertDoesNotExist()
    }

    @Test
    fun aMarathonGameEnds() {
        launchApp()
        play("Marathon")

        dropMany(Routes.GAME)

        await("game over") { snapshot(Routes.GAME).status == GameStatus.GAME_OVER }
    }

    @Test
    fun restartingAZenGameStartsAZenGame() {
        launchApp()
        play("Zen")
        dropMany(Routes.GAME)
        pause()

        composeRule.onNodeWithText("Restart").performClick()
        await("the new game") { snapshot(Routes.GAME).let { it.status == GameStatus.PLAYING && it.stats.pieces == 0 } }
        dropMany(Routes.GAME)

        assertStillPlaying(Routes.GAME)
    }

    @Test
    fun aContinuedZenGameStaysZenAlsoAfterRestart() {
        launchApp()
        play("Zen")
        dropMany(Routes.GAME)
        val score = snapshot(Routes.GAME).score
        pause()
        quitToMenu()

        continueFromMenu()

        assertEquals(score, snapshot(Routes.GAME_CONTINUE).score)
        composeRule.onNodeWithText("Resume").performClick()
        await("a running game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }
        dropMany(Routes.GAME_CONTINUE, before = HARD_DROPS)
        assertStillPlaying(Routes.GAME_CONTINUE)

        pause()
        composeRule.onNodeWithText("Restart").performClick()
        await("the new game") {
            snapshot(Routes.GAME_CONTINUE).let { it.status == GameStatus.PLAYING && it.stats.pieces == 0 }
        }
        dropMany(Routes.GAME_CONTINUE)
        assertStillPlaying(Routes.GAME_CONTINUE)
    }

    @Test
    fun aZenGameLeavesNoHighScore() {
        launchApp()
        play("Zen")
        dropMany(Routes.GAME)
        assertTrue("the game scored, so a table could take it", snapshot(Routes.GAME).score > 0)
        pause()
        quitToMenu()

        composeRule.onNodeWithText("High scores").performClick()
        awaitRoute(Routes.SCORES)

        await("the empty table") { count("No scores yet") == 1 }
        assertEquals(emptyList<Any>(), runBlocking { withTimeout(TIMEOUT_MS) { graph.highScores.scores.first() } })
    }

    @Test
    fun openingAndLeavingThePickerKeepsTheSavedGame() {
        createStore()
        val saved = seed()
        val writes = store.writes
        showApp()
        awaitContinue()

        openPicker()
        composeRule.onNodeWithText("Back").performClick()
        passTime()

        assertEquals(0, pickers())
        assertEquals("writes", writes, store.writes)
        assertEquals(saved, stored())
        continueFromMenu()
    }

    /**
     * The place of "Continue" is kept (APP.md section 11), also while the picker covers the menu.
     */
    @Test
    fun nothingMovesWhenContinueArrivesUnderThePicker() {
        createStore()
        seed()
        store.readGate = CompletableDeferred()
        showApp()
        val menu = boundsOf("AiTris", "Play", "High scores", "Settings")
        openPicker()
        val picker = boundsOf("Choose a mode", "Marathon", "Sprint 40", "Cheese 100", "Zen", "Back")
        assertEquals("Continue before the store has answered", 0, count("Continue"))

        store.readGate.complete(Unit)
        awaitContinue()
        composeRule.waitForIdle()

        assertEquals("the menu moved", menu, boundsOf("AiTris", "Play", "High scores", "Settings"))
        assertEquals("the picker moved", picker, boundsOf("Choose a mode", "Marathon", "Sprint 40", "Cheese 100", "Zen", "Back"))
        composeRule.onNodeWithText("Back").performClick()
        await("the picker closed") { pickers() == 0 }
        assertEquals("the menu moved", menu, boundsOf("AiTris", "Play", "High scores", "Settings"))
    }

    /**
     * Wherever the menu has its title and buttons, the picker shows its own content, the plain fill of
     * the level's frame or, outside the frame, plain background.
     */
    @Test
    fun nothingOfTheMenuShowsThroughThePicker() {
        createStore()
        seed()
        showApp()
        awaitContinue()
        val menu = boundsOf("AiTris", "Continue", "Play", "High scores", "Settings")
        openPicker()
        passTime()
        val own = boundsOf("Choose a mode", "Marathon", "Zen", "Sprint 40", "Cheese 100", "Back") + levelControls()
        val group = composeRule.onNodeWithTag(LEVEL_GROUP_TAG).fetchSemanticsNode().boundsInRoot
        val corner = with(composeRule.density) { GROUP_CORNER.toPx() }
        val border = with(composeRule.density) { GROUP_BORDER.toPx() }

        val pixels = composeRule.onRoot().captureToImage().toPixelMap()

        var checked = 0
        var showing = 0
        for (area in menu) {
            for (x in area.left.toInt() until area.right.toInt()) {
                for (y in area.top.toInt() until area.bottom.toInt()) {
                    val at = Offset(x.toFloat(), y.toFloat())
                    // The border and the rounded corners of the frame are neither fill nor background.
                    val inGroup = group.contains(at)
                    val onEdge = inGroup && (!group.deflate(border).contains(at) || group.isCorner(at, corner))
                    if (onEdge || own.any { it.contains(at) }) continue
                    checked++
                    val background = if (inGroup) DuskPalette.wellBackground else DuskPalette.background
                    val pixel = pixels[x, y]
                    val difference = maxOf(
                        abs(pixel.red - background.red),
                        abs(pixel.green - background.green),
                        abs(pixel.blue - background.blue),
                    )
                    if (difference > COLOR_TOLERANCE) showing++
                }
            }
        }
        assertTrue("too little of the menu's place was checked: $checked", checked > MIN_CHECKED_PIXELS)
        assertEquals("pixels of the menu that show, of $checked", 0, showing)
    }

    /** An update finds a paused daily game: the app starts without "Continue", and plays and saves as ever (#256). */
    @Test
    fun aSavedGameOfTheRemovedModeIsNotOfferedAndANewGameIsSavedOverIt() {
        createStore()
        val savedKey = stringPreferencesKey("saved_game")
        val scoresKey = stringPreferencesKey("daily_scores")
        runBlocking {
            withTimeout(TIMEOUT_MS) {
                store.edit {
                    it[savedKey] = OLD_DAILY_GAME
                    it[scoresKey] = OLD_DAILY_SCORES
                }
            }
        }
        showApp()
        openPicker()
        passTime()
        assertEquals("Continue for a game that cannot be read", 0, count("Continue"))

        composeRule.onNodeWithText("Marathon").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()
        pause()
        quitToMenu()

        continueFromMenu()
        assertEquals(GameMode.MARATHON, snapshot(Routes.GAME_CONTINUE).mode)
        val scores = runBlocking { withTimeout(TIMEOUT_MS) { store.data.first()[scoresKey] } }
        assertEquals(OLD_DAILY_SCORES, scores)
    }

    @Test
    fun choosingAModeGivesUpTheSavedGameOnce() {
        createStore()
        seed()
        val writes = store.writes
        showApp()
        awaitContinue()
        openPicker()
        passTime()
        assertEquals("writes with the picker open", writes, store.writes)

        composeRule.onNodeWithText("Marathon").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()
        passTime()

        // Nothing of the new game is stored until it is paused.
        assertNull(stored())
        assertEquals("writes", writes + 1, store.writes)
    }

    @Test
    fun aDoubleTapOnAModeGivesUpTheSavedGameOnce() {
        createStore()
        seed()
        val writes = store.writes
        showApp()
        awaitContinue()
        openPicker()

        composeRule.onNodeWithText("Zen").performClick()
        composeRule.onNodeWithText("Zen").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()
        passTime()

        assertEquals("writes", writes + 1, store.writes)
        assertEquals(Routes.MENU, previousRoute())
    }

    @Test
    fun leavingAGameShowsTheMenuWithoutThePicker() {
        launchApp()
        play("Zen")
        pause()

        quitToMenu()
        passTime()

        assertEquals(0, pickers())
    }

    @Test
    fun systemBackClosesThePickerAndTheNextLeavesTheApp() {
        launchApp()
        openPicker()

        pressSystemBack()
        await("the picker closed") { pickers() == 0 }

        assertFalse("the app was left", composeRule.runOnUiThread { composeRule.activity.isFinishing })
        assertEquals(Routes.MENU, currentRoute())
        pressSystemBack()
        await("the app left") { composeRule.runOnUiThread { composeRule.activity.isFinishing } }
    }

    /** The settings are held, so the game has no screen yet and the menu is still fading out. */
    @Test
    fun backWhileTheGameIsOpeningReturnsToTheMenuWithoutThePicker() {
        launchApp()
        store.readGate = CompletableDeferred()
        composeRule.chooseMode()
        composeRule.mainClock.advanceTimeBy(IN_TRANSITION_MS)
        composeRule.waitForIdle()
        assertEquals(Routes.GAME, currentRoute())
        assertEquals("the menu should still be composed", 1, pickers())

        pressSystemBack()

        awaitRoute(Routes.MENU)
        await("no picker") { pickers() == 0 }
        assertFalse(composeRule.isPlayfieldShown())
    }

    @Test
    fun backOnceTheGameShowsDuringTheTransitionPausesIt() {
        launchApp()
        composeRule.chooseMode()
        composeRule.advanceFramesUntilPlayfield()
        await("a running game") { snapshot(Routes.GAME).status == GameStatus.PLAYING }
        assertTrue("the transition has ended", visibleRoutes().contains(Routes.MENU))

        pressSystemBack()

        await("a paused game") { snapshot(Routes.GAME).status == GameStatus.PAUSED }
        assertEquals(Routes.GAME, currentRoute())
    }

    @Test
    fun theFirstSwipeAfterChoosingAModeMovesThePiece() {
        launchApp()
        composeRule.chooseMode()
        composeRule.advanceFramesUntilPlayfield()
        await("a running game") { snapshot(Routes.GAME).status == GameStatus.PLAYING }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        val before = checkNotNull(snapshot(Routes.GAME).active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            val cell = width / 10f
            down(center)
            moveTo(center + Offset(cell * 2f, 0f), delayMillis = 16)
            up()
        }

        await("the piece to the right") { checkNotNull(snapshot(Routes.GAME).active).x > before.x }
    }

    /** A dialog would take the focus, and the swipe made while it moves back is lost. */
    @Test
    fun thePickerLeavesTheFocusWithTheGameWindow() {
        launchApp()
        await("the focus") { composeRule.runOnUiThread { composeRule.activity.hasWindowFocus() } }

        openPicker()
        passTime()

        assertTrue(composeRule.runOnUiThread { composeRule.activity.hasWindowFocus() })
    }

    @Test
    fun thePickerIsClosedAfterTheProcessDied() {
        launchApp()
        openPicker()

        recreate(processDies = true)

        awaitRoute(Routes.MENU)
        passTime()
        assertEquals(0, pickers())
    }

    /** The activity is recreated after the choice and before the game's ViewModel exists. */
    @Test
    fun theChosenModeSurvivesARecreationBeforeTheGameStarts() {
        launchApp()
        store.readGate = CompletableDeferred()
        composeRule.chooseMode("Zen")
        awaitRoute(Routes.GAME)

        recreate(processDies = false)
        store.readGate.complete(Unit)
        await("the playfield") { composeRule.isPlayfieldShown() }
        awaitGame()
        dropMany(Routes.GAME)

        assertStillPlaying(Routes.GAME)
    }

    @Test
    fun marathonAndZenStartAtTheChosenLevel() {
        launchApp()
        openPicker()
        raiseLevel(times = 4, from = 1)
        passTime()
        composeRule.onNodeWithText("Marathon").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()
        assertEquals(5, snapshot(Routes.GAME).level)
        pause()
        quitToMenu()

        play("Zen")

        assertEquals(5, snapshot(Routes.GAME).level)
    }

    @Test
    fun aSprintStartsAtLevelOne() {
        createStore()
        seedLevel(12)
        showApp()
        openPicker()
        awaitLevel(12)

        composeRule.onNodeWithText("Sprint 40").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()

        assertEquals(1, snapshot(Routes.GAME).level)
    }

    @Test
    fun theChosenLevelIsStoredAndShownByTheNextStart() {
        createStore()
        seedLevel(19)
        showApp()
        openPicker()
        awaitLevel(19)

        raiseLevel(times = 1, from = 19)

        await("the stored level") { storedLevel() == 20 }
        // A new start of the app: nothing is left but what is stored.
        recreate(processDies = true, forgetState = true)
        awaitRoute(Routes.MENU)
        openPicker()
        awaitLevel(20)
    }

    /** A mode tapped while the host still waits for the level starts with the stored one. */
    @Test
    fun aModeTappedBeforeTheLevelIsLoadedStartsAtTheStoredOne() {
        createStore()
        seedLevel(12)
        // Holds back the reads that begin now, the host's among them, and no later one.
        val hostRead = CompletableDeferred<Unit>()
        store.readGate = hostRead
        showApp()
        openPicker()
        store.readGate = CompletableDeferred(Unit)

        composeRule.onNodeWithText("Zen").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()

        assertEquals(12, snapshot(Routes.GAME).level)
        hostRead.complete(Unit)
    }

    /** The game does not wait for the write: it starts with the level the picker shows. */
    @Test
    fun aGameChosenBeforeTheLevelIsWrittenStartsAtIt() {
        launchApp()
        openPicker()
        awaitLevel(1)
        store.writeGate = CompletableDeferred()
        raiseLevel(times = 2, from = 1)

        composeRule.onNodeWithText("Marathon").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()

        assertEquals(3, snapshot(Routes.GAME).level)
        assertNull(storedLevel())
        store.writeGate.complete(Unit)
    }

    @Test
    fun aHoldWritesTheLevelOnceWhenTheFingerLifts() {
        launchApp()
        openPicker()
        awaitLevel(1)
        val writes = store.writes

        holdRaise(HOLD_MS)
        awaitLevel(4)
        assertEquals("writes while holding", writes, store.writes)
        lift()
        passTime()

        assertEquals("writes", writes + 1, store.writes)
        assertEquals(4, storedLevel())
        // A new start of the app: nothing is left but what is stored.
        recreate(processDies = true, forgetState = true)
        awaitRoute(Routes.MENU)
        openPicker()
        awaitLevel(4)
    }

    @Test
    fun aTapWritesTheLevelOnce() {
        launchApp()
        openPicker()
        awaitLevel(1)
        val writes = store.writes

        raiseLevel(times = 1, from = 1)
        passTime()

        assertEquals("writes", writes + 1, store.writes)
        assertEquals(2, storedLevel())
    }

    @Test
    fun aHoldEndedByBackWritesTheLevelOnce() {
        launchApp()
        openPicker()
        awaitLevel(1)
        val writes = store.writes

        holdRaise(HOLD_MS)
        pressSystemBack()
        await("the picker closed") { pickers() == 0 }
        passTime()
        lift()

        assertEquals("writes", writes + 1, store.writes)
        assertEquals(4, storedLevel())
        openPicker()
        awaitLevel(4)
    }

    @Test
    fun aHoldEndedByTheBackgroundWritesTheLevelOnceAndStops() {
        launchApp()
        openPicker()
        awaitLevel(1)
        val writes = store.writes

        holdRaise(HOLD_MS)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        await("the stored level") { storedLevel() == 4 }
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        passTime()
        lift()
        passTime()

        awaitLevel(4)
        assertEquals("writes", writes + 1, store.writes)
        assertEquals(4, storedLevel())
    }

    /** Another finger chooses the mode: the game starts at the level shown, and it is stored. */
    @Test
    fun aModeChosenDuringAHoldStartsAtTheShownLevel() {
        launchApp()
        openPicker()
        awaitLevel(1)
        val plus = composeRule.onNodeWithContentDescription("Raise level").fetchSemanticsNode().boundsInRoot.center
        val marathon = composeRule.onNodeWithText("Marathon").fetchSemanticsNode().boundsInRoot.center

        composeRule.onRoot().performTouchInput { down(0, plus) }
        composeRule.mainClock.advanceTimeBy(HOLD_MS)
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            down(1, marathon)
            up(1)
        }
        awaitRoute(Routes.GAME)
        awaitGame()

        assertEquals(4, snapshot(Routes.GAME).level)
        await("the stored level") { storedLevel() == 4 }
    }

    /** "Continue" keeps the level of the saved game, and so does "Restart" after it. */
    @Test
    fun aContinuedGameKeepsItsLevelAlsoAfterRestart() {
        createStore()
        seedLevel(3)
        val game = Game(GameConfig(seed = 42, startLevel = 14))
        game.start()
        runBlocking { withTimeout(TIMEOUT_MS) { SavedGameRepository(store).save(game.save()) } }
        showApp()

        continueFromMenu()

        assertEquals(14, snapshot(Routes.GAME_CONTINUE).level)
        composeRule.onNodeWithText("Restart").performClick()
        await("the new game") { snapshot(Routes.GAME_CONTINUE).status == GameStatus.PLAYING }
        assertEquals(14, snapshot(Routes.GAME_CONTINUE).level)
    }

    @Test
    fun playAgainKeepsTheLevel() {
        createStore()
        seedLevel(8)
        showApp()
        openPicker()
        awaitLevel(8)
        composeRule.onNodeWithText("Marathon").performClick()
        awaitRoute(Routes.GAME)
        awaitGame()
        dropMany(Routes.GAME)
        await("game over") { count("Play again") == 1 }
        // The buttons of the result take no touches at first.
        composeRule.mainClock.advanceTimeBy(RESULT_CLOSED_MS)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Play again").performClick()

        await("the new game") { snapshot(Routes.GAME).status == GameStatus.PLAYING }
        assertEquals(8, snapshot(Routes.GAME).level)
    }

    /** Puts a finger on "Raise level" and holds it for [millis] of the clock, rounded up to whole frames. */
    private fun holdRaise(millis: Long) {
        composeRule.onNodeWithContentDescription("Raise level").performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    private fun lift() {
        composeRule.onRoot().performTouchInput { up() }
        composeRule.waitForIdle()
    }

    private fun seedLevel(level: Int) {
        runBlocking { withTimeout(TIMEOUT_MS) { SettingsRepository(store).setStartLevel(level) } }
    }

    private fun storedLevel(): Int? =
        runBlocking { withTimeout(TIMEOUT_MS) { store.data.first()[intPreferencesKey("start_level")] } }

    private fun awaitLevel(level: Int) {
        await("level $level") {
            composeRule.onAllNodesWithContentDescription("Starting level $level, for Marathon and Zen")
                .fetchSemanticsNodes().size == 1
        }
    }

    private fun raiseLevel(times: Int, from: Int) {
        awaitLevel(from)
        for (level in from + 1..from + times) {
            composeRule.onNodeWithContentDescription("Raise level").performClick()
            awaitLevel(level)
        }
    }

    /** Whether [at] lies in one of the squares of side [corner] at the corners of this. */
    private fun Rect.isCorner(at: Offset, corner: Float): Boolean =
        (at.x < left + corner || at.x > right - corner) && (at.y < top + corner || at.y > bottom - corner)

    /** The minus, the number and the plus. */
    private fun levelControls(): List<Rect> =
        listOf("Lower level", "Starting level 1, for Marathon and Zen", "Raise level")
            .map { composeRule.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot }

    private fun boundsOf(vararg texts: String): List<Rect> =
        texts.map { composeRule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }

    private fun openPicker() {
        composeRule.onNodeWithText("Play").performClick()
        composeRule.mainClock.advanceTimeBy(AFTER_DOUBLE_TAP_MS)
        composeRule.waitForIdle()
        assertEquals(1, pickers())
    }

    private fun pickers(): Int = composeRule.onAllNodesWithTag(MODE_PICKER_TAG).fetchSemanticsNodes().size

    private fun play(mode: String) {
        composeRule.chooseMode(mode)
        awaitRoute(Routes.GAME)
        awaitGame()
    }

    /** Waits for the game and for the full screen, so that the board and the buttons no longer move. */
    private fun awaitGame() {
        await("the playfield") { composeRule.isPlayfieldShown() }
        composeRule.awaitFullScreen(composeRule.activity)
        composeRule.mainClock.advanceTimeByFrame()
    }

    /** [HARD_DROPS] hard drops on a game of [route] that has [before] locked pieces. */
    private fun dropMany(route: String, before: Int = 0) {
        val game = viewModel(route)
        composeRule.runOnUiThread { repeat(HARD_DROPS) { game.onInput(Input.HardDrop) } }
        await("the drops") {
            val now = snapshot(route)
            now.stats.pieces >= before + HARD_DROPS || now.status == GameStatus.GAME_OVER
        }
    }

    private fun assertStillPlaying(route: String) {
        assertEquals(GameStatus.PLAYING, snapshot(route).status)
    }

    private fun pause() {
        composeRule.onNodeWithContentDescription("Pause").performClick()
        await("the pause overlay") { count("Quit to menu") == 1 }
    }

    private fun quitToMenu() {
        composeRule.onNodeWithText("Quit to menu").performClick()
        awaitRoute(Routes.MENU)
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun continueFromMenu() {
        awaitContinue()
        composeRule.onNodeWithText("Continue").performClick()
        awaitRoute(Routes.GAME_CONTINUE)
        awaitGame()
    }

    private fun awaitContinue() {
        await("Continue") { count("Continue") == 1 }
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
     * Saves the screen's state, takes the screen down and builds it again, as a recreated activity
     * does. When [processDies], the ViewModels are lost too; when [forgetState], the saved state, as
     * when the app is started anew.
     */
    private fun recreate(processDies: Boolean, forgetState: Boolean = false) {
        composeRule.runOnUiThread {
            val values = savedState.performSave()
            savedState = SaveableStateRegistry(values.takeUnless { forgetState }) { true }
            if (processDies) models = Models()
            shown = false
        }
        await("the screen gone") { !composed }
        composeRule.runOnUiThread { shown = true }
        await("the screen back") { composed }
    }

    private fun pressSystemBack() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun count(text: String): Int = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** Waits until [route] is the only visible entry, so that it is resumed and takes taps. */
    private fun awaitRoute(route: String) {
        await("route $route") { currentRoute() == route && visibleRoutes() == listOf(route) }
    }

    private fun currentRoute(): String? = composeRule.runOnUiThread { navController.currentDestination?.route }

    private fun previousRoute(): String? =
        composeRule.runOnUiThread { navController.previousBackStackEntry?.destination?.route }

    private fun visibleRoutes(): List<String?> =
        composeRule.runOnUiThread { navController.visibleEntries.value.map { it.destination.route } }

    /** Lets [HELD_MS] of real time pass, with frames. */
    private fun passTime() {
        val until = System.currentTimeMillis() + HELD_MS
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
