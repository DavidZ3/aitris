package dev.aitris.ui.menu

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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.engine.GameMode
import dev.aitris.ui.theme.DuskPalette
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

/** Enough frames for a changed level to be drawn. */
private const val FRAMES_MS = 50L

/** The mode picker alone, over something clickable that must get none of its touches. Manual clock. */
@RunWith(AndroidJUnit4::class)
class ModePickerTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val modes = mutableListOf<GameMode>()
    private var backs = 0
    private var clicksBehind = 0

    private var shown by mutableStateOf(true)

    private var level by mutableStateOf<Int?>(1)
    private val chosenLevels = mutableListOf<Int>()
    private val savedLevels = mutableListOf<Int>()

    /** The picker's lifecycle, so that a test can send the app to the background. */
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    @Before
    fun holdTheClock() {
        composeRule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        composeRule.mainClock.autoAdvance = false
    }

    private fun show(width: Int? = null, height: Int = 700, fontScale: Float = 1f, doubleTapMs: Long? = null) {
        composeRule.setContent {
            val density = LocalDensity.current.density
            val configuration = LocalViewConfiguration.current
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale),
                LocalLifecycleOwner provides owner,
                LocalViewConfiguration provides
                    if (doubleTapMs == null) configuration else configuration.withDoubleTapTimeout(doubleTapMs),
            ) {
                Box(if (width == null) Modifier.fillMaxSize() else Modifier.size(width.dp, height.dp)) {
                    Box(Modifier.fillMaxSize().testTag("behind").clickable { clicksBehind++ })
                    if (shown) {
                        ModePicker(
                            startLevel = level,
                            onStartLevel = {
                                chosenLevels.add(it)
                                level = it
                            },
                            onMode = { modes.add(it) },
                            onBack = { backs++ },
                            onSaveLevel = { savedLevels.add(it) },
                        )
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

    /** The title, the level and the five buttons, top to bottom, none over another. */
    private fun assertInOrder() {
        val items = listOf(bounds("Choose a mode"), levelBounds()) +
            listOf("Marathon", "Zen", "Sprint 40", "Cheese 100", "Back").map { bounds(it) }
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
        composeRule.onNodeWithText("Cheese 100").assertWidthIsEqualTo(240.dp)
        composeRule.onNodeWithText("Zen").assertWidthIsEqualTo(240.dp)
    }

    /** Minus, plus, four modes and "Back" are all there is. */
    @Test
    fun offersNothingElse() {
        show()

        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(MODE_PICKER_TAG)))
            .assertCountEquals(7)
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
    fun cheeseChoosesCheeseOnce() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Cheese 100")

        assertCalls(modes = listOf(GameMode.CHEESE), backs = 0)
    }

    @Test
    fun zenChoosesZenOnce() {
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        tap("Zen")

        assertCalls(modes = listOf(GameMode.ZEN), backs = 0)
    }

    /** Nothing runs while the picker only stands there (APP.md section 3). */
    @Test
    fun theShownPickerAsksForNoFrames() {
        show()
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
                ModePicker(startLevel = 1, onStartLevel = {}, onMode = {}, onBack = {}, onSaveLevel = {})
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
        for (label in listOf("Choose a mode", "Marathon", "Sprint 40", "Cheese 100", "Zen", "Back")) {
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
        for (label in listOf("Marathon", "Sprint 40", "Cheese 100", "Zen", "Back")) {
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

    private fun levelBounds(): Rect = composeRule.onNode(hasContentDescription("Starting level", substring = true))
        .fetchSemanticsNode().boundsInRoot

    private fun lower() = composeRule.onNodeWithContentDescription("Lower level")

    private fun raise() = composeRule.onNodeWithContentDescription("Raise level")

    private fun step(button: SemanticsNodeInteraction) {
        button.performClick()
        advance(FRAMES_MS)
    }

    private fun assertLevelShown(expected: Int) {
        composeRule.onNodeWithContentDescription("Starting level $expected, for Marathon and Zen").assertIsDisplayed()
    }

    @Test
    fun plusAndMinusChangeTheLevelByOneAndStartNothing() {
        level = 5
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        step(raise())
        step(raise())
        step(lower())

        assertEquals(listOf(6, 7, 6), chosenLevels)
        assertLevelShown(6)
        // Screen readers say the new level by themselves.
        composeRule.onNode(hasContentDescription("Starting level", substring = true))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertCalls(modes = emptyList(), backs = 0)
    }

    @Test
    fun theLevelStopsAtOne() {
        level = 2
        show()
        advance(AFTER_DOUBLE_TAP_MS)
        lower().assertIsEnabled()

        step(lower())
        lower().assertIsNotEnabled()
        raise().assertIsEnabled()
        step(lower())

        assertEquals(listOf(1), chosenLevels)
        assertLevelShown(1)
    }

    @Test
    fun theLevelStopsAtTwenty() {
        level = 19
        show()
        advance(AFTER_DOUBLE_TAP_MS)
        raise().assertIsEnabled()

        step(raise())
        raise().assertIsNotEnabled()
        lower().assertIsEnabled()
        step(raise())

        assertEquals(listOf(20), chosenLevels)
        assertLevelShown(20)
    }

    @Test
    fun anUnknownLevelCannotBeChangedAndTheModesStillWork() {
        level = null
        show()
        advance(AFTER_DOUBLE_TAP_MS)

        lower().assertIsNotEnabled()
        raise().assertIsNotEnabled()
        tap("Zen")

        assertCalls(modes = listOf(GameMode.ZEN), backs = 0)
    }

    /** The second tap of a double tap on "Play" can land on a step button too. */
    @Test
    fun aStepWithinTheDoubleTapTimeoutChangesNothing() {
        level = 5
        show()
        advance(TOO_EARLY_MS)

        raise().performClick()
        lower().performClick()
        advance(AFTER_DOUBLE_TAP_MS)

        assertEquals(emptyList<Int>(), chosenLevels)
    }

    @Test
    fun theLevelStandsWithMarathonAndZenAndNotWithSprintOrCheese() {
        show()

        val group = composeRule.onNodeWithTag(LEVEL_GROUP_TAG).fetchSemanticsNode().boundsInRoot
        fun inside(item: Rect) = item.left >= group.left && item.right <= group.right &&
            item.top >= group.top && item.bottom <= group.bottom
        assertTrue("level", inside(levelBounds()))
        assertTrue("Marathon", inside(bounds("Marathon")))
        assertTrue("Zen", inside(bounds("Zen")))
        assertTrue("Sprint is below the group", bounds("Sprint 40").top >= group.bottom)
        assertTrue("Cheese is below the group", bounds("Cheese 100").top >= group.bottom)
        composeRule.onNodeWithText("Level", useUnmergedTree = true).assertExists()
    }

    @Test
    fun theStepButtonsAreBigEnoughForAThumb() {
        show(width = 360)

        for (button in listOf(lower(), raise())) {
            button.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        for (label in listOf("Marathon", "Zen", "Sprint 40", "Cheese 100")) {
            composeRule.onNodeWithText(label).assertTouchHeightIsEqualTo(48.dp)
        }
    }

    @Test
    fun nothingMovesWhenTheLevelGetsASecondDigit() {
        level = 9
        show()
        advance(AFTER_DOUBLE_TAP_MS)
        fun places() = listOf("Choose a mode", "Marathon", "Zen", "Sprint 40", "Cheese 100", "Back").map { bounds(it) } +
            listOf(levelBounds()) +
            listOf(lower(), raise()).map { it.fetchSemanticsNode().boundsInRoot }
        val before = places()

        step(raise())

        assertLevelShown(10)
        assertEquals(before, places())
    }

    @Test
    fun fitsA360DpWideScreenWithLargerFonts() {
        level = 20
        show(width = 360, fontScale = 1.3f)

        assertInOrder()
        for (label in listOf("Choose a mode", "Marathon", "Sprint 40", "Cheese 100", "Zen", "Back")) {
            composeRule.onNodeWithText(label).assertIsDisplayed()
            assertEquals("lines of $label", 1, linesOf(label))
        }
        lower().assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        raise().assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        assertLevelShown(20)
    }

    /** Lets exactly [millis] of the clock pass: not rounded up to whole frames. */
    private fun pass(millis: Long) {
        composeRule.mainClock.advanceTimeBy(millis, ignoreFrameDuration = true)
        composeRule.waitForIdle()
    }

    private fun showAt(start: Int) {
        level = start
        show()
        advance(AFTER_DOUBLE_TAP_MS)
    }

    private fun press(button: SemanticsNodeInteraction) {
        button.performTouchInput { down(center) }
        composeRule.waitForIdle()
    }

    /** Lifts the finger, wherever on the screen it is. */
    private fun lift() {
        composeRule.onRoot().performTouchInput { up() }
        composeRule.waitForIdle()
    }

    private fun assertSteps(shown: Int?, saved: List<Int>) {
        assertEquals("level", shown, level)
        assertEquals("saves", saved, savedLevels)
    }

    @Test
    fun holdingPlusStepsAfter400MsAndThenEvery100Ms() {
        showAt(1)

        press(raise())
        pass(399L)
        assertSteps(1, emptyList())
        pass(1L)
        assertSteps(2, emptyList())
        pass(99L)
        assertSteps(2, emptyList())
        pass(1L)
        assertSteps(3, emptyList())
        pass(1_699L)
        assertSteps(19, emptyList())
        pass(1L)
        assertEquals("level after 2.2 s", 20, level)
        pass(100L)

        // At the limit the hold has ended, with the finger still down.
        assertSteps(20, listOf(20))
        pass(2_000L)
        lift()
        pass(1_000L)
        assertSteps(20, listOf(20))
        assertEquals((2..20).toList(), chosenLevels)
        raise().assertIsNotEnabled()
    }

    @Test
    fun holdingMinusStopsAtOne() {
        showAt(20)

        press(lower())
        pass(2_300L)
        assertSteps(1, listOf(1))
        pass(2_000L)
        lift()

        assertSteps(1, listOf(1))
        assertEquals((19 downTo 1).toList(), chosenLevels)
        lower().assertIsNotEnabled()
    }

    @Test
    fun aReleaseAfterRepeatsAddsNothingAndSavesOnce() {
        showAt(5)

        press(raise())
        pass(650L)
        assertSteps(8, emptyList())
        lift()
        pass(1_000L)

        assertSteps(8, listOf(8))
        assertEquals(listOf(6, 7, 8), chosenLevels)
    }

    @Test
    fun aReleaseBefore400MsIsATap() {
        showAt(5)

        press(raise())
        pass(399L)
        lift()
        pass(1_000L)

        assertSteps(6, listOf(6))
        assertEquals(listOf(6), chosenLevels)
    }

    @Test
    fun aTapAfterAHoldStepsAndSavesAgain() {
        showAt(5)
        press(raise())
        pass(450L)
        lift()

        press(raise())
        pass(50L)
        lift()
        step(lower())

        assertSteps(6, listOf(6, 7, 6))
    }

    @Test
    fun aClickWithoutATouchStillStepsAfterAHold() {
        showAt(5)
        press(raise())
        pass(450L)
        lift()

        raise().performSemanticsAction(SemanticsActions.OnClick)
        pass(FRAMES_MS)

        assertSteps(7, listOf(6, 7))
    }

    @Test
    fun aFingerThatMovesWithinTheButtonKeepsRepeating() {
        showAt(5)

        press(raise())
        pass(450L)
        composeRule.onRoot().performTouchInput { moveBy(Offset(3f, 3f)) }
        pass(100L)

        assertSteps(7, emptyList())
        lift()
        assertSteps(7, listOf(7))
    }

    @Test
    fun aFingerThatLeavesTheButtonEndsTheHold() {
        showAt(5)

        press(raise())
        pass(500L)
        composeRule.onRoot().performTouchInput { moveBy(Offset(0f, 200f)) }
        pass(1_000L)
        assertSteps(7, listOf(7))

        // Coming back does not start it again.
        composeRule.onRoot().performTouchInput { moveBy(Offset(0f, -200f)) }
        pass(1_000L)
        lift()
        assertSteps(7, listOf(7))
    }

    @Test
    fun aFingerThatLeavesBeforeTheFirstRepeatChangesNothing() {
        showAt(5)

        press(raise())
        pass(200L)
        composeRule.onRoot().performTouchInput { moveBy(Offset(0f, 200f)) }
        pass(1_000L)
        lift()

        assertSteps(5, emptyList())
    }

    /** A drag that scrolls the picker, while the finger stays on the button that moves with it. */
    private fun dragToScroll() {
        val title = bounds("Choose a mode")
        composeRule.onRoot().performTouchInput { moveBy(Offset(0f, -(viewConfiguration.touchSlop + 5f))) }
        pass(FRAMES_MS)
        assertTrue("the picker did not scroll", bounds("Choose a mode").bottom < title.bottom)
    }

    @Test
    fun aPressThatBecomesAScrollNeitherStepsNorRepeats() {
        level = 5
        show(width = 360, height = 300)
        advance(AFTER_DOUBLE_TAP_MS)

        press(raise())
        pass(100L)
        dragToScroll()
        pass(1_000L)
        lift()

        assertSteps(5, emptyList())
    }

    @Test
    fun aRepeatThatBecomesAScrollEnds() {
        level = 5
        show(width = 360, height = 300)
        advance(AFTER_DOUBLE_TAP_MS)

        press(raise())
        pass(500L)
        dragToScroll()
        pass(1_000L)
        assertSteps(7, listOf(7))
        lift()

        assertSteps(7, listOf(7))
    }

    @Test
    fun aPickerThatIsLeftDuringAHoldSavesAndStops() {
        showAt(1)

        press(raise())
        pass(500L)
        shown = false
        pass(FRAMES_MS)
        assertSteps(3, listOf(3))
        pass(2_000L)

        assertSteps(3, listOf(3))
    }

    @Test
    fun goingToTheBackgroundEndsTheHoldAtOnce() {
        showAt(1)

        press(raise())
        pass(500L)
        composeRule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        composeRule.waitForIdle()
        assertSteps(3, listOf(3))
        pass(1_000L)
        composeRule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        pass(1_000L)
        lift()

        assertSteps(3, listOf(3))
    }

    @Test
    fun aHoldThatBeganTooEarlyNeitherStepsNorRepeats() {
        level = 5
        show()
        advance(TOO_EARLY_MS)

        press(raise())
        pass(2_000L)
        lift()

        assertSteps(5, emptyList())
        assertEquals(emptyList<Int>(), chosenLevels)
    }

    @Test
    fun nothingRunsOnceTheFingerIsUp() {
        showAt(5)
        press(raise())
        pass(450L)
        lift()
        pass(1_000L)

        composeRule.runOnIdle {
            assertFalse(Recomposer.runningRecomposers.value.any { it.hasPendingWork })
        }
        assertSteps(6, listOf(6))
    }

    private fun centreOf(button: SemanticsNodeInteraction): Offset = button.fetchSemanticsNode().boundsInRoot.center

    /** A second finger taps [button] while the first stays where it is. */
    private fun tapWithASecondFinger(button: SemanticsNodeInteraction) {
        val at = centreOf(button)
        composeRule.onRoot().performTouchInput {
            down(1, at)
            up(1)
        }
        pass(FRAMES_MS)
    }

    @Test
    fun aPressOnADisabledButtonNeverRepeats() {
        showAt(1)
        val minus = centreOf(lower())
        composeRule.onRoot().performTouchInput { down(0, minus) }
        pass(100L)

        tapWithASecondFinger(raise())
        pass(2_000L)
        assertSteps(2, listOf(2))
        composeRule.onRoot().performTouchInput { up(0) }
        pass(FRAMES_MS)

        assertSteps(2, listOf(2))
    }

    @Test
    fun aTapOfTheOtherButtonDuringAHoldAddsOneSaveOnly() {
        showAt(5)
        val plus = centreOf(raise())
        composeRule.onRoot().performTouchInput { down(0, plus) }
        pass(450L)

        tapWithASecondFinger(lower())
        assertSteps(5, listOf(5))
        pass(150L)
        composeRule.onRoot().performTouchInput { up(0) }
        pass(1_000L)

        assertSteps(7, listOf(5, 7))
    }

    /** The app leaves and is back before the next step of the hold is due. */
    private fun pauseAndResume() {
        composeRule.runOnUiThread {
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        composeRule.waitForIdle()
    }

    @Test
    fun aShortPauseBeforeTheFirstRepeatEndsTheHold() {
        showAt(5)
        press(raise())
        pass(100L)

        pauseAndResume()
        pass(1_000L)
        assertSteps(5, emptyList())
        lift()
        pass(FRAMES_MS)

        assertSteps(5, emptyList())
    }

    @Test
    fun aShortPauseBetweenTwoRepeatsEndsTheHold() {
        showAt(1)
        press(raise())
        pass(450L)

        pauseAndResume()
        pass(1_000L)
        lift()
        pass(FRAMES_MS)

        assertSteps(2, listOf(2))
    }
}
