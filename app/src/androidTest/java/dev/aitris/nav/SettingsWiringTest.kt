package dev.aitris.nav

import dev.aitris.game.BEST_TAG
import dev.aitris.data.HighScore
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assert
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.PLAYFIELD_TAG
import dev.aitris.RecordingFeedback
import dev.aitris.awaitSystemBars
import dev.aitris.chooseMode
import dev.aitris.closeAppStore
import dev.aitris.data.AppGraph
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.data.SettingsRepository
import dev.aitris.engine.Board
import dev.aitris.engine.GameStatus
import dev.aitris.game.GESTURE_AREA_TAG
import dev.aitris.game.GameViewModel
import dev.aitris.game.NEXT_COLUMN_TAG
import dev.aitris.input.SwipeSensitivity
import dev.aitris.isPlayfieldShown
import dev.aitris.ui.theme.DuskPalette
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real time for the DataStore, which works on an IO thread that Compose idling does not wait for. */
private const val TIMEOUT_MS = 10_000L

/** Longer than a screen transition, so that the screen is drawn opaque. */
private const val SETTLE_MS = 1_000L

/** Real time in which a load that is not held back would long have arrived. */
private const val HELD_LOAD_MS = 1_000L

private const val FRAME_MS = 16L

/** APP.md section 4: the ghost outline lies 6% into the cell. */
private const val GHOST_INSET = 0.06f
private const val COLOR_TOLERANCE = 0.02f

/**
 * The stored settings of the graph take effect in the game that the navigation host opens. The
 * settings live in a DataStore in a temporary file, one per test; the frame clock is manual.
 */
@RunWith(AndroidJUnit4::class)
class SettingsWiringTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** A DataStore whose reads can be held back. */
    private class GatedStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        var readGate = CompletableDeferred(Unit)

        override val data: Flow<Preferences> = flow {
            readGate.await()
            emitAll(delegate.data)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            delegate.updateData(transform)
    }

    private class NoViewModelYet : RuntimeException()

    private val job = Job()
    private lateinit var file: File
    private lateinit var store: GatedStore
    private lateinit var graph: AppGraph
    private lateinit var navController: NavHostController

    /** One for each game screen, in the order they were opened. */
    private val feedbacks = mutableListOf<RecordingFeedback>()

    @Before
    fun showApp() {
        // A new file for each test: a file may have only one live DataStore per process.
        file = File(composeRule.activity.cacheDir, "settings-wiring-${UUID.randomUUID()}.preferences_pb")
        store = GatedStore(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file },
        )
        graph = AppGraph(store)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            navController = rememberNavController()
            AiTrisNavHost(navController, graph, createFeedback = { RecordingFeedback().also { feedbacks += it } })
        }
        composeRule.waitForIdle()
    }

    @After
    fun closeStore() {
        composeRule.closeAppStore(graph, job) { store.readGate.complete(Unit) }
        file.delete()
    }

    @Test
    fun theGhostIsDrawnWithTheDefaultSettings() {
        play()

        val samples = ghostSamples()

        samples.forEach { assertNear(samples.outline, it) }
    }

    /** The stored score reaches a game opened from the menu, through the nav host and the graph. */
    @Test
    fun aStoredBestScoreIsShownBesideTheBoard() {
        runBlocking { graph.highScores.submit(HighScore(24_310L, 4, 31, 1L)) }
        play()

        await("the best score") { composeRule.onAllNodesWithTag(BEST_TAG).fetchSemanticsNodes().isNotEmpty() }

        composeRule.onNodeWithTag(BEST_TAG).assert(hasText("24310"))
    }

    @Test
    fun theGhostTurnedOffOnTheSettingsScreenIsNotDrawn() {
        turnOffOnTheSettingsScreen("Ghost piece", GameSettings(ghost = false))
        play()

        val samples = ghostSamples()

        samples.forEach { assertNear(DuskPalette.wellBackground, it) }
    }

    @Test
    fun hapticsOffReachesTheFeedback() {
        assertApplied(GameSettings(haptics = false)) { setHaptics(false) }
    }

    @Test
    fun soundOffReachesTheFeedback() {
        assertApplied(GameSettings(sound = false)) { setSound(false) }
    }

    @Test
    fun musicOffReachesTheFeedback() {
        assertApplied(GameSettings(music = false)) { setMusic(false) }
    }

    @Test
    fun ghostOffReachesTheFeedback() {
        assertApplied(GameSettings(ghost = false)) { setGhost(false) }
    }

    @Test
    fun nothingOfTheGameExistsUntilTheSettingsHaveLoaded() {
        write { setMusic(false) }
        store.readGate = CompletableDeferred()
        composeRule.chooseMode()
        awaitRoute(Routes.GAME)
        val until = System.currentTimeMillis() + HELD_LOAD_MS
        await("the held load to have had its time") { System.currentTimeMillis() >= until }

        assertFalse("a playfield before the settings", composeRule.isPlayfieldShown())
        assertFalse("a game before the settings", hasGameViewModel())
        assertEquals("feedback before the settings", 0, feedbacks.size)
        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        assertNear(DuskPalette.background, pixels[pixels.width / 2, pixels.height / 2])

        store.readGate.complete(Unit)
        await("the playfield") { composeRule.isPlayfieldShown() }

        assertTrue("no game once the settings are loaded", hasGameViewModel())
        await("a running game") { composeRule.runOnUiThread { gameViewModel().state.value.status } == GameStatus.PLAYING }
        assertEquals(listOf(listOf(GameSettings(music = false))), applied())
    }

    @Test
    fun byDefaultTheNextGameHasTheNextPiecesBesideTheBoard() {
        play()

        assertPlace(NextPieces.RIGHT)
    }

    @Test
    fun leftChosenOnTheSettingsScreenReachesTheNextGame() {
        choose("Left", NextPieces.LEFT)
        play()

        assertPlace(NextPieces.LEFT)
    }

    @Test
    fun topChosenOnTheSettingsScreenReachesTheNextGame() {
        choose("Top", NextPieces.TOP)
        play()

        assertPlace(NextPieces.TOP)
    }

    @Test
    fun aContinuedGameFollowsThePlaceChosenSinceItWasLeft() {
        play()
        quitToMenu()
        choose("Top", NextPieces.TOP)
        continueGame()
        assertPlace(NextPieces.TOP)

        quitToMenu()
        choose("Left", NextPieces.LEFT)
        continueGame()
        assertPlace(NextPieces.LEFT)
    }

    /** The last game got [place], and shows the next pieces in the top bar for Top and beside the board else. */
    private fun assertPlace(place: NextPieces) {
        assertEquals(place, applied().last().last().nextPieces)
        val inBar = if (place == NextPieces.TOP) 1 else 0
        assertEquals(inBar, composeRule.onAllNodesWithTag("next2").fetchSemanticsNodes().size)
        assertEquals(1 - inBar, composeRule.onAllNodesWithTag(NEXT_COLUMN_TAG).fetchSemanticsNodes().size)
    }

    private fun quitToMenu() {
        composeRule.onNodeWithContentDescription("Pause").performClick()
        await("the pause overlay") {
            composeRule.onAllNodesWithText("Quit to menu").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Quit to menu").performClick()
        awaitRoute(Routes.MENU)
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun continueGame() {
        await("Continue") { composeRule.onAllNodesWithText("Continue").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Continue").performClick()
        awaitRoute(Routes.GAME_CONTINUE)
        await("the playfield") { composeRule.isPlayfieldShown() }
        composeRule.awaitSystemBars(composeRule.activity, visible = false)
        composeRule.mainClock.advanceTimeByFrame()
    }

    /** From the menu: taps [label] on the Settings screen and returns to the menu. */
    private fun choose(label: String, place: NextPieces) {
        open("Settings", Routes.SETTINGS)
        await("the switches") { composeRule.onAllNodes(isToggleable()).fetchSemanticsNodes().size == 4 }
        composeRule.onNodeWithText(label).performScrollTo().performClick()
        await("$label in the store of the graph") { stored().nextPieces == place }
        composeRule.onNodeWithText("Back").performClick()
        awaitRoute(Routes.MENU)
    }

    @Test
    fun aChangedSettingAppliesToTheNextGame() {
        play()
        composeRule.onNodeWithContentDescription("Pause").performClick()
        await("the pause overlay") {
            composeRule.onAllNodesWithText("Quit to menu").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Quit to menu").performClick()
        awaitRoute(Routes.MENU)
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
        composeRule.mainClock.advanceTimeByFrame()

        turnOffOnTheSettingsScreen("Music", GameSettings(music = false))
        play()

        assertEquals(listOf(listOf(GameSettings()), listOf(GameSettings(music = false))), applied())
    }

    /** 0.35 of a cell is a step on High (0.3) and none on Normal (0.4). */
    @Test
    fun highSensitivityChosenOnTheSettingsScreenReachesTheGesturesOfTheGame() {
        open("Settings", Routes.SETTINGS)
        await("the switches") { composeRule.onAllNodes(isToggleable()).fetchSemanticsNodes().size == 4 }
        composeRule.onNodeWithText("High").performScrollTo().performClick()
        await("High in the store of the graph") { stored().swipeSensitivity == SwipeSensitivity.HIGH }
        composeRule.onNodeWithText("Back").performClick()
        awaitRoute(Routes.MENU)
        play()

        assertEquals(1, columnsMovedByAShortDrag())
    }

    @Test
    fun theSameShortDragMovesNothingOnNormalSensitivity() {
        play()

        assertEquals(0, columnsMovedByAShortDrag())
    }

    /** Drags 0.35 of a cell to the right and returns how far that moved the piece. */
    private fun columnsMovedByAShortDrag(): Int {
        val cell = composeRule.onNodeWithTag(PLAYFIELD_TAG).fetchSemanticsNode().size.width / Board.WIDTH.toFloat()
        val drag = cell * 0.35f
        val slop = 10f * composeRule.activity.resources.displayMetrics.density
        assertTrue("cells too small for this test: $cell px", drag > slop)
        val before = pieceColumn()

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            down(center)
            moveBy(Offset(drag, 0f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS / 10)

        return pieceColumn() - before
    }

    private fun pieceColumn(): Int =
        composeRule.runOnUiThread { checkNotNull(gameViewModel().state.value.active).x }

    private fun assertApplied(expected: GameSettings, change: suspend SettingsRepository.() -> Unit) {
        write(change)

        play()

        assertEquals(listOf(listOf(expected)), applied())
    }

    private fun applied(): List<List<GameSettings>> =
        composeRule.runOnUiThread { feedbacks.map { it.applied } }

    private fun write(change: suspend SettingsRepository.() -> Unit) {
        runBlocking { withTimeout(TIMEOUT_MS) { graph.settings.change() } }
    }

    private fun stored(): GameSettings =
        runBlocking { withTimeout(TIMEOUT_MS) { graph.settings.settings.first() } }

    /** From the menu: taps the row labelled [label] on the Settings screen and returns to the menu. */
    private fun turnOffOnTheSettingsScreen(label: String, expected: GameSettings) {
        open("Settings", Routes.SETTINGS)
        await("the switches") { composeRule.onAllNodes(isToggleable()).fetchSemanticsNodes().size == 4 }
        composeRule.onNodeWithText(label).performClick()
        await("$label off in the store of the graph") { stored() == expected }
        composeRule.onNodeWithText("Back").performClick()
        awaitRoute(Routes.MENU)
    }

    /**
     * Taps "Play" and waits for the game, which appears once its settings have loaded, and for the
     * full screen, so that the board and the buttons no longer move.
     */
    private fun play() {
        composeRule.chooseMode()
        awaitRoute(Routes.GAME)
        await("the playfield") { composeRule.isPlayfieldShown() }
        composeRule.awaitSystemBars(composeRule.activity, visible = false)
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

    /** Advances frame by frame until [condition] holds, for at most [TIMEOUT_MS] of real time. */
    private fun await(description: String, condition: () -> Boolean) {
        composeRule.waitUntil(description, TIMEOUT_MS) {
            composeRule.mainClock.advanceTimeByFrame()
            condition()
        }
    }

    /** Whether the game route holds a [GameViewModel]. Asking does not create one. */
    private fun hasGameViewModel(): Boolean = composeRule.runOnUiThread {
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
                throw NoViewModelYet()
        }
        val provider = ViewModelProvider(navController.getBackStackEntry(Routes.GAME).viewModelStore, factory)
        try {
            provider[GameViewModel::class.java]
            true
        } catch (expected: NoViewModelYet) {
            false
        }
    }

    private fun gameViewModel(): GameViewModel =
        ViewModelProvider(navController.getBackStackEntry(Routes.GAME))[GameViewModel::class.java]

    /** The pixels where the left side of each ghost cell's outline lies, and the color it has there. */
    private class GhostSamples(val outline: Color, private val pixels: List<Color>) : Iterable<Color> {
        override fun iterator(): Iterator<Color> = pixels.iterator()
    }

    private fun ghostSamples(): GhostSamples {
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
        val snapshot = composeRule.runOnUiThread { gameViewModel().state.value }
        assertEquals(GameStatus.PLAYING, snapshot.status)
        val active = snapshot.active
        val ghost = snapshot.ghost
        assertNotNull(active)
        assertNotNull(ghost)
        val activeCells = active!!.cells().toSet()
        val cells = ghost!!.cells().filter { it.y < Board.VISIBLE_HEIGHT && it !in activeCells }
        assertEquals("the ghost lies clear of the piece that has just spawned", 4, cells.size)

        val bitmap = composeRule.onNodeWithTag(PLAYFIELD_TAG).captureToImage().asAndroidBitmap()
        val cell = bitmap.width / Board.WIDTH.toFloat()
        // The board shows 20 rows, or 22 with the pieces beside it.
        val rows = (bitmap.height / cell).roundToInt()
        val pixels = cells.map {
            val x = (it.x + GHOST_INSET) * cell
            val y = (rows - 1 - it.y + 0.5f) * cell
            val argb = bitmap.getPixel(x.toInt(), y.toInt())
            Color(AndroidColor.red(argb), AndroidColor.green(argb), AndroidColor.blue(argb))
        }
        val outline = DuskPalette.ghosts.getValue(active.type)
            .compositeOver(DuskPalette.wellBackground)
        return GhostSamples(outline, pixels)
    }

    private fun assertNear(expected: Color, actual: Color) {
        val difference = maxOf(
            abs(expected.red - actual.red),
            abs(expected.green - actual.green),
            abs(expected.blue - actual.blue),
        )
        assertTrue("expected $expected, got $actual", difference <= COLOR_TOLERANCE)
    }
}
