package dev.stackfall.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.engine.GameMode
import dev.stackfall.ui.theme.DuskPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Well inside the double tap timeout (300 ms). */
private const val TOO_EARLY_MS = 250L

/** Past the double tap timeout. */
private const val AFTER_DOUBLE_TAP_MS = 500L

/** The mode picker alone, over something clickable that must get none of its touches. Manual clock. */
@RunWith(AndroidJUnit4::class)
class ModePickerTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val modes = mutableListOf<GameMode>()
    private var backs = 0
    private var clicksBehind = 0

    private var shown by mutableStateOf(true)
    private var dailyBest by mutableStateOf<String?>(null)

    @Before
    fun holdTheClock() {
        composeRule.mainClock.autoAdvance = false
    }

    private fun show(width: Int? = null, height: Int = 700, fontScale: Float = 1f, doubleTapMs: Long? = null) {
        composeRule.setContent {
            val density = LocalDensity.current.density
            val configuration = LocalViewConfiguration.current
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale),
                LocalViewConfiguration provides
                    if (doubleTapMs == null) configuration else configuration.withDoubleTapTimeout(doubleTapMs),
            ) {
                Box(if (width == null) Modifier.fillMaxSize() else Modifier.size(width.dp, height.dp)) {
                    Box(Modifier.fillMaxSize().testTag("behind").clickable { clicksBehind++ })
                    if (shown) {
                        ModePicker(onMode = { modes.add(it) }, onBack = { backs++ }, dailyBest = { dailyBest })
                    }
                }
            }
        }
    }

    private fun ViewConfiguration.withDoubleTapTimeout(millis: Long): ViewConfiguration =
        object : ViewConfiguration by this {
            override val doubleTapTimeoutMillis = millis
        }

    private fun advance(millis: Long) {
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    private fun tap(label: String) {
        composeRule.onNodeWithText(label).performClick()
        composeRule.waitForIdle()
    }

    private fun bounds(label: String): Rect = composeRule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot

    private fun linesOf(label: String): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first().lineCount
    }

    private fun assertCalls(modes: List<GameMode>, backs: Int) {
        assertEquals("onMode", modes, this.modes)
        assertEquals("onBack", backs, this.backs)
        assertEquals("clicks behind", 0, clicksBehind)
    }

    /** The title and the five buttons, top to bottom, none over another. */
    private fun assertInOrder() {
        val items = listOf("Choose a mode", "Marathon", "Sprint 40", "Daily challenge", "Zen", "Back").map { bounds(it) }
        items.zipWithNext().forEach { (above, below) ->
            assertTrue("out of order: $items", above.bottom <= below.top)
        }
        items.forEach { assertEquals("not centred: $items", items[0].center.x, it.center.x, 1f) }
    }

    @Test
    fun showsTheTitleAndTheButtonsInOrder() {
        show()

        assertInOrder()
        composeRule.onNodeWithText("Marathon").assertWidthIsEqualTo(240.dp)
        composeRule.onNodeWithText("Sprint 40").assertWidthIsEqualTo(240.dp)
        composeRule.onNodeWithText("Zen").assertWidthIsEqualTo(240.dp)
        composeRule.onNodeWithText("Daily challenge").assertWidthIsEqualTo(240.dp)
    }

    /** Four modes and "Back" are all there is. */
    @Test
    fun offersNothingElse() {
        show()

        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(MODE_PICKER_TAG)))
            .assertCountEquals(5)
    }

    @Test
    fun marathonChoosesMarathonOnce() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Marathon")

        assertCalls(modes = listOf(GameMode.MARATHON), backs = 0)
    }

    @Test
    fun sprintChoosesSprintOnce() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Sprint 40")

        assertCalls(modes = listOf(GameMode.SPRINT), backs = 0)
    }

    @Test
    fun zenChoosesZenOnce() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Zen")

        assertCalls(modes = listOf(GameMode.ZEN), backs = 0)
    }

    @Test
    fun dailyChallengeChoosesDailyOnce() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Daily challenge")

        assertCalls(modes = listOf(GameMode.DAILY), backs = 0)
    }

    private fun lineBounds(): Rect = composeRule.onNodeWithTag(DAILY_BEST_TAG).fetchSemanticsNode().boundsInRoot

    /** Its own height: an empty line has no width, and so no bounds on screen. */
    private fun lineHeight(): Int = composeRule.onNodeWithTag(DAILY_BEST_TAG).fetchSemanticsNode().size.height

    private fun items(): List<Rect> =
        listOf("Choose a mode", "Marathon", "Sprint 40", "Daily challenge", "Zen", "Back").map { bounds(it) }

    /** The empty line keeps the height of its text, so that no button moves when the store answers. */
    @Test
    fun theLineUnderDailyIsEmptyButAsHighAsItsTextAndNothingMovesWhenTheTextArrives() {
        show()
        val empty = lineHeight()
        val before = items()
        composeRule.onNodeWithText("Not played yet").assertDoesNotExist()

        dailyBest = "Not played yet"
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Not played yet").assertIsDisplayed()
        assertEquals("moved", before, items())
        assertTrue("no height while empty: $empty", empty > 0)
        assertEquals("height", empty, lineHeight())
    }

    @Test
    fun theLineIsMutedAndStandsBetweenDailyAndZen() {
        dailyBest = "Best today: 12345"
        show()

        val line = lineBounds()
        assertTrue(bounds("Daily challenge").bottom <= line.top)
        assertTrue(line.bottom <= bounds("Zen").top)
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Best today: 12345").fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertEquals(DuskPalette.textMuted, layouts.first().layoutInput.style.color)
    }

    /** Nothing runs while the picker only stands there (APP.md section 3). */
    @Test
    fun theShownPickerAsksForNoFrames() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)
        dailyBest = "Not played yet"
        advance(AFTER_DOUBLE_TAP_MS)

        composeRule.runOnIdle {
            assertFalse(Recomposer.runningRecomposers.value.any { it.hasPendingWork })
        }
    }

    @Test
    fun backCallsOnlyOnBack() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Back")

        assertCalls(modes = emptyList(), backs = 1)
    }

    /** A tap that comes too early is dropped, not kept for later. */
    @Test
    fun aModeTappedWithinTheDoubleTapTimeoutIsNotChosen() {
        show()
        advance(TOO_EARLY_MS)

        tap("Marathon")
        tap("Zen")
        advance(AFTER_DOUBLE_TAP_MS)

        assertCalls(modes = emptyList(), backs = 0)
    }

    @Test
    fun backTappedWithinTheDoubleTapTimeoutDoesNothing() {
        show()
        advance(TOO_EARLY_MS)

        tap("Back")
        advance(AFTER_DOUBLE_TAP_MS)

        assertCalls(modes = emptyList(), backs = 0)
    }

    /** The second tap of a slow double tap on "Play": down within the timeout, up after it. */
    @Test
    fun aPressOnAModeThatBeganTooEarlyChoosesNothing() {
        show()
        advance(TOO_EARLY_MS)

        pressUntilAfterTheTimeout("Zen")

        assertCalls(modes = emptyList(), backs = 0)
        tap("Zen")
        assertCalls(modes = listOf(GameMode.ZEN), backs = 0)
    }

    @Test
    fun aPressOnBackThatBeganTooEarlyDoesNothing() {
        show()
        advance(TOO_EARLY_MS)

        pressUntilAfterTheTimeout("Back")

        assertCalls(modes = emptyList(), backs = 0)
        tap("Back")
        assertCalls(modes = emptyList(), backs = 1)
    }

    private fun pressUntilAfterTheTimeout(label: String) {
        composeRule.onNodeWithText(label).performTouchInput { down(center) }
        advance(TOO_EARLY_MS)
        composeRule.onNodeWithText(label).performTouchInput { up() }
        composeRule.waitForIdle()
    }

    @Test
    fun theWaitIsTheDoubleTapTimeoutOfTheDevice() {
        show(doubleTapMs = 1_000L)
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Zen")
        tap("Back")
        assertCalls(modes = emptyList(), backs = 0)

        advance(AFTER_DOUBLE_TAP_MS + 100L)
        tap("Zen")
        assertCalls(modes = listOf(GameMode.ZEN), backs = 0)
    }

    @Test
    fun aPickerThatAppearsAgainWaitsAgain() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)
        shown = false
        advance(TOO_EARLY_MS)
        shown = true
        advance(TOO_EARLY_MS)

        tap("Zen")
        tap("Back")

        assertCalls(modes = emptyList(), backs = 0)
    }

    @Test
    fun touchesBesideTheButtonsDoNotReachWhatIsUnderneath() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        // The corners and the title: everywhere the picker covers, not only its middle.
        composeRule.onRoot().performTouchInput {
            click(Offset(1f, 1f))
            advanceEventTime(500L)
            click(Offset(width - 2f, height - 2f))
        }
        composeRule.onNodeWithText("Choose a mode").performTouchInput { click() }
        composeRule.waitForIdle()

        assertCalls(modes = emptyList(), backs = 0)
    }

    /** Over white, so that a cover that lets anything through shows. */
    @Test
    fun coversWhatIsBehindWithTheOpaqueBackground() {
        composeRule.mainClock.autoAdvance = true
        composeRule.setContent {
            Box(Modifier.size(384.dp, 700.dp).testTag("screen").background(Color.White)) {
                ModePicker(onMode = {}, onBack = {})
            }
        }

        val pixels = composeRule.onNodeWithTag("screen").captureToImage().toPixelMap()
        val background = DuskPalette.background
        for ((x, y) in listOf(1 to 1, pixels.width - 2 to pixels.height - 2)) {
            val actual = pixels[x, y]
            assertEquals("red", background.red, actual.red, 2f / 255f)
            assertEquals("green", background.green, actual.green, 2f / 255f)
            assertEquals("blue", background.blue, actual.blue, 2f / 255f)
        }
    }

    @Test
    fun fitsA384DpWideScreen() {
        show(width = 384)

        assertInOrder()
        for (label in listOf("Choose a mode", "Marathon", "Sprint 40", "Daily challenge", "Zen", "Back")) {
            composeRule.onNodeWithText(label).assertIsDisplayed()
            assertEquals("lines of $label", 1, linesOf(label))
        }
        val screen = composeRule.onNodeWithTag(MODE_PICKER_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals("centred", screen.center.x, bounds("Zen").center.x, 1f)
    }

    @Test
    fun doubleFontScaleKeepsEveryButtonOnScreenAndOnOneLine() {
        show(width = 384, fontScale = 2f)

        assertInOrder()
        composeRule.onNodeWithText("Choose a mode").assertIsDisplayed()
        for (label in listOf("Marathon", "Sprint 40", "Daily challenge", "Zen", "Back")) {
            composeRule.onNodeWithText(label).assertIsDisplayed()
            assertEquals("lines of $label", 1, linesOf(label))
        }
    }

    @Test
    fun aShortScreenWithLargeFontScrollsToBack() {
        show(width = 320, height = 180, fontScale = 2f)
        advance(AFTER_DOUBLE_TAP_MS)
        composeRule.onNodeWithText("Choose a mode").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsNotDisplayed()

        // Scrolling runs on frames of the clock.
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithText("Back").performScrollTo()
        composeRule.mainClock.autoAdvance = false
        advance(AFTER_DOUBLE_TAP_MS)

        composeRule.onNodeWithText("Back").assertIsDisplayed()
        tap("Back")
        assertCalls(modes = emptyList(), backs = 1)
    }
}
