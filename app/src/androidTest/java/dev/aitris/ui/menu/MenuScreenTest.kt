package dev.aitris.ui.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.aitris.BuildConfig
import dev.aitris.ui.theme.DuskPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val SCREEN_TAG = "screen"
private const val VERSION = "v${BuildConfig.VERSION_NAME}"

/** Longer than the double tap timeout, after which the mode picker takes taps. */
private const val AFTER_DOUBLE_TAP_MS = 500L

/** The menu with all its buttons, and with the mode picker over it, on a 384 x 700 dp screen. */
class MenuScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var stats = 0

    private fun show(fontScale: Float) {
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                Box(Modifier.size(width = 384.dp, height = 700.dp).testTag(SCREEN_TAG)) {
                    MenuScreen(
                        onPlay = {},
                        onScores = {},
                        onStats = { stats++ },
                        onSettings = {},
                        hasSavedGame = true,
                        onContinue = {},
                        startLevel = 1,
                        onStartLevel = {},
                        onSaveStartLevel = {},
                    )
                }
            }
        }
    }

    private fun bounds(label: String): Rect = composeRule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot

    private fun assertFits(labels: List<String>) {
        val screen = composeRule.onNodeWithTag(SCREEN_TAG).fetchSemanticsNode().boundsInRoot
        for (label in labels) {
            composeRule.onNodeWithText(label).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
                .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            assertEquals("lines of $label", 1, layouts.first().lineCount)
            // Not hasVisualOverflow: it is also true for a text that is narrower than its width limit.
            val layout = layouts.first()
            assertTrue("$label is cut off", !layout.didOverflowHeight && layout.getLineRight(0) - layout.getLineLeft(0) <= layout.size.width + 1f)
            val node = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            assertEquals("$label is clipped", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
            val own = bounds(label)
            assertTrue("$label leaves the screen", own.top >= screen.top && own.bottom <= screen.bottom)
        }
        labels.map { bounds(it) }.zipWithNext().forEach { (above, below) ->
            assertTrue("out of order or overlapping: $labels", above.bottom <= below.top)
        }
    }

    private val menu = listOf("AiTris", "Continue", "Play", "High scores", "Statistics", "Settings")

    @Test
    fun theMenuFits() {
        show(fontScale = 1f)

        assertFits(menu)
    }

    @Test
    fun theMenuFitsWithDoubleFontScale() {
        show(fontScale = 2f)

        assertFits(menu)
    }

    @Test
    fun theModePickerOverTheMenuFitsWithDoubleFontScale() {
        show(fontScale = 2f)

        composeRule.onNodeWithText("Play").performClick()
        composeRule.waitForIdle()

        assertFits(
            listOf(
                "Choose a mode", "Marathon", "Zen", "Sprint 40", "Cheese 100", "Back",
            ),
        )
    }

    @Test
    fun theVersionStandsInTheBottomRightCorner() {
        show(fontScale = 1f)

        assertVersionInTheCorner()
    }

    @Test
    fun theVersionCoversNothingWithDoubleFontScale() {
        show(fontScale = 2f)

        assertVersionInTheCorner()
    }

    private fun assertVersionInTheCorner() {
        val density = composeRule.density.density
        composeRule.onNodeWithText(VERSION).assertIsDisplayed().assertHasNoClickAction()
        val screen = composeRule.onNodeWithTag(SCREEN_TAG).fetchSemanticsNode().boundsInRoot
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(VERSION).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertEquals("the faint color", DuskPalette.version, layouts.single().layoutInput.style.color)
        val version = bounds(VERSION)
        assertTrue("$version is not at the right of $screen", screen.right - version.right in 0f..40f * density)
        assertTrue("$version is not at the bottom of $screen", screen.bottom - version.bottom in 0f..64f * density)
        for (label in menu) assertTrue("the version lies over $label", !version.overlaps(bounds(label)))
    }

    @Test
    fun theModePickerDoesNotShowTheVersion() {
        show(fontScale = 1f)

        composeRule.onNodeWithText("Play").performClick()
        composeRule.onNodeWithText(VERSION).assertDoesNotExist()

        composeRule.mainClock.advanceTimeBy(AFTER_DOUBLE_TAP_MS)
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithText(VERSION).assertIsDisplayed()
    }

    @Test
    fun statisticsCallsItsOwnCallbackOnce() {
        show(fontScale = 1f)

        composeRule.onNodeWithText("Statistics").performClick()

        composeRule.runOnIdle { assertEquals(1, stats) }
    }
}
