package dev.aitris.game

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Rect as ViewRect
import android.os.Build
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import dev.aitris.MainActivity
import dev.aitris.PLAYFIELD_TAG
import dev.aitris.advanceFramesUntil
import dev.aitris.awaitFullScreen
import dev.aitris.awaitSystemBars
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.data.SettingsRepository
import dev.aitris.data.dataStore
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.startGameFromMenu
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TOP_BAR_TAG = "topBar"
private val PREVIEW_TAGS = listOf("holdPreview", "next0", "next1", "next2")

/** Where the node is laid out, not clipped by its parents, so an overflow is visible to a test. */
private fun SemanticsNodeInteraction.layoutRect(): Rect {
    val node = fetchSemanticsNode()
    return node.size.toSize().toRect().translate(node.positionInRoot)
}

private fun ComposeTestRule.rectOf(tag: String): Rect = onNodeWithTag(tag).layoutRect()

private fun Rect.holds(inner: Rect): Boolean =
    inner.left >= left && inner.top >= top && inner.right <= right && inner.bottom <= bottom

/** The well is 1:2, inside the gesture area and centered in it. */
private fun ComposeTestRule.assertWellFitsGestureArea() {
    val area = rectOf(GESTURE_AREA_TAG)
    val well = rectOf(PLAYFIELD_TAG)
    assertEquals("the well must be twice as high as wide: $well", well.width * 2f, well.height, 1f)
    assertTrue("the well $well must lie inside the gesture area $area", area.holds(well))
    assertEquals("horizontal centering", area.center.x, well.center.x, 1f)
    assertEquals("vertical centering", area.center.y, well.center.y, 1f)
}

/**
 * The whole game screen on the device, reached through the menu: what is on it and where.
 * See APP.md section 6.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenLayoutTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    /** These tests are about the top bar with the next pieces in it, which is the setting Top. */
    @Before
    fun startGame() {
        storePlace(NextPieces.TOP)
        composeRule.startGameFromMenu()
        composeRule.awaitSystemBars(composeRule.activity, visible = false)
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
    }

    @Test
    fun hasNoControlButtons() {
        for (description in listOf("Hold", "Left", "Rotate clockwise", "Hard drop")) {
            composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().let {
                assertTrue("$description is still on the screen", it.isEmpty())
            }
        }
    }

    @Test
    fun wellTakesAlmostTheWholeWidth() {
        val root = composeRule.onRoot().layoutRect()
        val well = composeRule.rectOf(PLAYFIELD_TAG)

        assertTrue("well ${well.width} of root ${root.width}", well.width >= root.width * 0.85f)
        assertTrue("the well $well must lie inside the root $root", root.holds(well))
        composeRule.assertWellFitsGestureArea()
    }

    @Test
    fun topBarIsAboveTheGestureArea() {
        val bar = composeRule.rectOf(TOP_BAR_TAG)
        val area = composeRule.rectOf(GESTURE_AREA_TAG)
        val root = composeRule.onRoot().layoutRect()
        val density = composeRule.activity.resources.displayMetrics.density

        assertTrue("top bar $bar must be above the gesture area $area", bar.bottom <= area.top)
        assertTrue("top bar must not overlap the well", bar.bottom <= composeRule.rectOf(PLAYFIELD_TAG).top)
        assertEquals("left padding", PADDING_DP * density, area.left - root.left, 1f)
        assertEquals("right padding", PADDING_DP * density, root.right - area.right, 1f)
    }

    @Test
    fun holdHudAndThreeNextPreviewsSitInTheTopBarWithoutOverlapping() {
        val bar = composeRule.rectOf(TOP_BAR_TAG)
        val previews = PREVIEW_TAGS.map { composeRule.rectOf(it) }
        // A new game shows "0" twice (score and lines) and "1" once (level).
        val texts = listOf("HOLD", "NEXT", "SCORE", "LEVEL", "LINES", "0", "1").flatMap { text ->
            val nodes = composeRule.onAllNodesWithText(text)
            List(nodes.fetchSemanticsNodes().size) { nodes[it].layoutRect() }
        }
        assertEquals("labels and HUD values", 8, texts.size)

        val items = previews + texts
        items.forEach { assertTrue("$it must lie inside the top bar $bar", bar.holds(it)) }
        for (i in items.indices) {
            for (j in i + 1 until items.size) {
                assertTrue("${items[i]} overlaps ${items[j]}", !items[i].overlaps(items[j]))
            }
        }
    }

    @Test
    fun pauseButtonIsTheRightMostThingInTheTopBar() {
        val bar = composeRule.rectOf(TOP_BAR_TAG)
        val button = composeRule.rectOf("pauseButton")
        val density = composeRule.activity.resources.displayMetrics.density
        val others = PREVIEW_TAGS.map { composeRule.rectOf(it) } +
            listOf("HOLD", "NEXT", "SCORE", "LEVEL", "LINES", "0", "1").flatMap { text ->
                val nodes = composeRule.onAllNodesWithText(text)
                List(nodes.fetchSemanticsNodes().size) { nodes[it].layoutRect() }
            }

        assertEquals("width", PAUSE_DP * density, button.width, 1f)
        assertEquals("height", PAUSE_DP * density, button.height, 1f)
        assertTrue("$button must lie inside the top bar $bar", bar.holds(button))
        assertEquals("at the end of the top bar", bar.right, button.right, 1f)
        for (other in others) {
            assertTrue("$button overlaps $other", !button.overlaps(other))
            assertTrue("$other must be left of the pause button $button", other.right <= button.left)
        }
    }

    @Test
    fun showsExactlyThreeNextPreviews() {
        for (index in 0..2) {
            assertEquals(1, composeRule.onAllNodesWithTag("next$index").fetchSemanticsNodes().size)
        }
        assertEquals(0, composeRule.onAllNodesWithTag("next3").fetchSemanticsNodes().size)
    }

    @Test
    fun activityIsLockedToPortrait() {
        val activity = composeRule.activity
        val info = activity.packageManager.getActivityInfo(activity.componentName, 0)

        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, info.screenOrientation)
    }

    @After
    fun restoreTheDefault() {
        storePlace(GameSettings().nextPieces)
    }

    private fun storePlace(place: NextPieces) {
        runBlocking {
            withTimeout(STORE_TIMEOUT_MS) { SettingsRepository(composeRule.activity.dataStore).setNextPieces(place) }
        }
    }

    private companion object {
        const val STORE_TIMEOUT_MS = 10_000L
        const val PADDING_DP = 8f
        const val PAUSE_DP = 40f
        const val SETTLE_MS = 100L
    }
}

/**
 * The game screen in a box of a fixed size, so phone widths other than the emulator's are covered.
 * The window insets are consumed, so the box stands for the area left for the content.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenSizeTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View
    private var density = 0f

    @Before
    fun manualClock() {
        composeRule.mainClock.autoAdvance = false
    }

    /** The owner's phone: 384 x 832 dp, less about 58 dp kept clear at the top and bottom. */
    @Test
    fun onA384DpWidePhoneTheWellTakesAtLeast85PercentOfTheWidth() {
        show(384.dp, 774.dp)

        val well = composeRule.rectOf(PLAYFIELD_TAG)
        assertTrue("well is ${well.width / density} dp wide", well.width >= 384 * 0.85f * density)
        // Height is the limit: 774 - 2 x 8 padding - 60 top bar - 8 spacing.
        assertEquals(690f, well.height / density, 1f)
        composeRule.assertWellFitsGestureArea()
    }

    @Test
    fun onAShortScreenTheWellShrinksInsteadOfOverflowing() {
        show(384.dp, 400.dp)

        assertEquals(316f, composeRule.rectOf(PLAYFIELD_TAG).height / density, 1f)
        composeRule.assertWellFitsGestureArea()
    }

    @Test
    fun onATallNarrowScreenTheWellFillsTheWidth() {
        show(300.dp, 800.dp)

        assertEquals(284f, composeRule.rectOf(PLAYFIELD_TAG).width / density, 1f)
        composeRule.assertWellFitsGestureArea()
    }

    @Test
    fun topBarAndPreviewsHaveTheSpecSizes() {
        show(384.dp, 774.dp)

        val bar = composeRule.rectOf(TOP_BAR_TAG)
        // Relative to the box: on a screen smaller than the box, the box starts above the window.
        assertEquals("top padding", 8f, (bar.top - composeRule.rectOf("screen").top) / density, 1f)
        assertEquals("top bar height", 60f, bar.height / density, 1f)
        assertEquals("spacing", 8f, (composeRule.rectOf(GESTURE_AREA_TAG).top - bar.bottom) / density, 1f)
        val sizes = listOf(44f, 44f, 30f, 30f)
        PREVIEW_TAGS.zip(sizes).forEach { (tag, size) ->
            val preview = composeRule.rectOf(tag)
            assertEquals("width of $tag", size, preview.width / density, 1f)
            assertEquals("height of $tag", size, preview.height / density, 1f)
            assertEquals("$tag sits on the bottom of the bar", bar.bottom, preview.bottom, 1f)
        }
    }

    /** In a Sprint the time stands where the level was, and the bar still holds everything. */
    @Test
    fun onA384DpWidePhoneTheTopBarOfASprintHoldsTheTime() {
        val sprint = GameViewModel(configFactory = { GameConfig(seed = 1L, mode = GameMode.SPRINT) })
        show(384.dp, 774.dp, sprint)

        assertEquals(0, composeRule.onAllNodesWithText("LEVEL").fetchSemanticsNodes().size)
        val bar = composeRule.rectOf(TOP_BAR_TAG)
        val button = composeRule.rectOf("pauseButton")
        // A new game shows "0" once, the score, and "40", the lines left.
        val texts = listOf("HOLD", "NEXT", "SCORE", "TIME", "LEFT", "0", "40").flatMap { text ->
            val nodes = composeRule.onAllNodesWithText(text)
            List(nodes.fetchSemanticsNodes().size) { nodes[it].layoutRect() }
        } + composeRule.rectOf(HUD_TIME_TAG)
        assertEquals("labels and HUD values", 8, texts.size)

        val items = PREVIEW_TAGS.map { composeRule.rectOf(it) } + texts + button
        items.forEach { assertTrue("$it must lie inside the top bar $bar", bar.holds(it)) }
        for (i in items.indices) {
            for (j in i + 1 until items.size) {
                assertTrue("${items[i]} overlaps ${items[j]}", !items[i].overlaps(items[j]))
            }
        }
    }

    /** The bars are hidden, so only the cutout inset keeps the top bar clear of a camera hole. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun topBarStaysBelowADisplayCutout() {
        val top = topBarTopUnderACutout(NextPieces.TOP)

        assertEquals(CUTOUT_PX + 8f * density, top, 1f)
    }

    /** With the pieces beside the board the header starts right under the cutout. */
    @Test
    fun theSideHeaderStaysBelowADisplayCutout() {
        val top = topBarTopUnderACutout(NextPieces.RIGHT)

        assertEquals(CUTOUT_PX.toFloat(), top, 1f)
    }

    /** Where "topBar" begins on a screen with a cutout, in pixels from the top. Sets [density]. */
    @OptIn(ExperimentalTestApi::class)
    private fun topBarTopUnderACutout(place: NextPieces): Float {
        val cutout = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, CUTOUT_PX, 0, 0))
            .build()
        composeRule.setContent {
            // No activity in the context, so the screen leaves the system bars alone. Hiding them
            // animates the window's real insets, and an animation gets past the override.
            val context = LocalContext.current.applicationContext
            CompositionLocalProvider(LocalContext provides context) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(cutout)) {
                    Box(Modifier.fillMaxSize().testTag("screen")) {
                        GameScreen(onQuit = {}, settings = GameSettings(nextPieces = place))
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        density = composeRule.density.density

        return composeRule.rectOf(TOP_BAR_TAG).top - composeRule.rectOf("screen").top
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun gestureAreaIsExcludedFromTheSystemGestures() {
        show(384.dp, 774.dp)

        val area = composeRule.rectOf(GESTURE_AREA_TAG)
        val excluded = composeRule.runOnIdle { view.systemGestureExclusionRects.toList() }
        assertEquals(1, excluded.size)
        assertRect(area, excluded.single())
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun theExclusionIsThereOnlyWhilePlaying() {
        val viewModel = GameViewModel()
        show(384.dp, 774.dp, viewModel)
        // The bars hide in real time, and the area is compared across the whole test.
        composeRule.awaitFullScreen(view.context as Activity)
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        val area = composeRule.rectOf(GESTURE_AREA_TAG)

        fun expect(status: GameStatus, change: () -> Unit) {
            composeRule.runOnUiThread(change)
            composeRule.advanceFramesUntil("$status") {
                composeRule.runOnUiThread { viewModel.state.value.status } == status
            }
            composeRule.mainClock.advanceTimeBy(SETTLE_MS)
            assertEquals("the gesture area while $status", area, composeRule.rectOf(GESTURE_AREA_TAG))
            val excluded = composeRule.runOnIdle { view.systemGestureExclusionRects.toList() }
            if (status == GameStatus.PLAYING) {
                assertEquals("excluded while $status", 1, excluded.size)
                assertRect(area, excluded.single())
            } else {
                assertEquals("excluded while $status", emptyList<ViewRect>(), excluded)
            }
        }

        expect(GameStatus.PLAYING) {}
        expect(GameStatus.PAUSED) { viewModel.pause() }
        expect(GameStatus.PLAYING) { viewModel.resume() }
        expect(GameStatus.GAME_OVER) { repeat(HARD_DROPS) { viewModel.onInput(Input.HardDrop) } }
        expect(GameStatus.PLAYING) { viewModel.restart() }
    }

    private fun assertRect(expected: Rect, actual: ViewRect) {
        val topLeft = Offset(actual.left.toFloat(), actual.top.toFloat())
        val bottomRight = Offset(actual.right.toFloat(), actual.bottom.toFloat())
        assertEquals("left", expected.left, topLeft.x, 1f)
        assertEquals("top", expected.top, topLeft.y, 1f)
        assertEquals("right", expected.right, bottomRight.x, 1f)
        assertEquals("bottom", expected.bottom, bottomRight.y, 1f)
    }

    private fun show(width: Dp, height: Dp, viewModel: GameViewModel? = null) {
        composeRule.setContent {
            view = LocalView.current
            Box(
                Modifier
                    .requiredSize(width, height)
                    .consumeWindowInsets(WindowInsets.safeDrawing)
                    .testTag("screen"),
            ) {
                val settings = GameSettings(nextPieces = NextPieces.TOP)
                if (viewModel == null) {
                    GameScreen(onQuit = {}, settings = settings)
                } else {
                    GameScreen(onQuit = {}, viewModel = viewModel, settings = settings)
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        density = composeRule.density.density
    }

    private companion object {
        const val HARD_DROPS = 60
        const val CUTOUT_PX = 120
        const val SETTLE_MS = 100L
    }
}
