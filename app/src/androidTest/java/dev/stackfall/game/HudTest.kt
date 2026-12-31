package dev.stackfall.game

import android.view.Choreographer
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackfall.ui.theme.DuskPalette
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val FONT_SCALES = listOf(1f, 1.3f, 2f)

/** Checks that the HUD labels, formats, styles and lays out score, level and lines as APP.md section 6 describes. */
class HudTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showsValues() {
        composeRule.setContent { Hud(score = 1234, level = 3, lines = 25, palette = DuskPalette) }
        composeRule.onNodeWithText("SCORE").assertExists()
        composeRule.onNodeWithText("1234").assertExists()
        composeRule.onNodeWithText("3").assertExists()
        composeRule.onNodeWithText("25").assertExists()
    }

    @Test
    fun showsAllThreeLabels() {
        composeRule.setContent { Hud(score = 0, level = 1, lines = 0, palette = DuskPalette) }
        composeRule.onNodeWithText("SCORE").assertExists()
        composeRule.onNodeWithText("LEVEL").assertExists()
        composeRule.onNodeWithText("LINES").assertExists()
    }

    @Test
    fun formatsScoreWithoutThousandsSeparatorsAndWithoutOverflow() {
        composeRule.setContent { Hud(score = 3_000_000_000L, level = 1, lines = 0, palette = DuskPalette) }
        composeRule.onNodeWithText("3000000000").assertExists()
        composeRule.onNodeWithText("3,000,000,000").assertDoesNotExist()
    }

    @Test
    fun showsLevelAndLinesAsTheirOwnValues() {
        composeRule.setContent { Hud(score = 0, level = 12, lines = 7, palette = DuskPalette) }
        composeRule.onNodeWithText("12").assertExists()
        composeRule.onNodeWithText("7").assertExists()
    }

    @Test
    fun putsEachValueUnderItsOwnLabel() {
        composeRule.setContent { Hud(score = 1234, level = 3, lines = 25, palette = DuskPalette) }
        assertValueUnderLabel(label = "SCORE", value = "1234")
        assertValueUnderLabel(label = "LEVEL", value = "3")
        assertValueUnderLabel(label = "LINES", value = "25")
    }

    @Test
    fun laysOutScoreThenLevelThenLines() {
        composeRule.setContent { Hud(score = 1234, level = 3, lines = 25, palette = DuskPalette) }
        val score = composeRule.onNodeWithText("SCORE").fetchSemanticsNode().boundsInRoot.center.x
        val level = composeRule.onNodeWithText("LEVEL").fetchSemanticsNode().boundsInRoot.center.x
        val lines = composeRule.onNodeWithText("LINES").fetchSemanticsNode().boundsInRoot.center.x
        assertTrue("SCORE must be left of LEVEL", score < level)
        assertTrue("LEVEL must be left of LINES", level < lines)
    }

    @Test
    fun usesSpecColorsSizesAndTabularDigits() {
        composeRule.setContent { Hud(score = 1234, level = 3, lines = 25, palette = DuskPalette) }
        for (label in listOf("SCORE", "LEVEL", "LINES")) {
            assertEquals("color of $label", DuskPalette.textMuted, styleOf(label).color)
            assertEquals("font size of $label", 10.sp, styleOf(label).fontSize)
        }
        for (value in listOf("1234", "3", "25")) {
            assertEquals("color of $value", DuskPalette.text, styleOf(value).color)
            assertEquals("font size of $value", 18.sp, styleOf(value).fontSize)
            assertEquals("font features of $value", "tnum", styleOf(value).fontFeatureSettings)
        }
    }

    /**
     * Spreads the three columns across the full width with equal gaps: before the first column,
     * between columns and after the last column. Single-digit values keep each label the widest
     * item in its column, so the label bounds are the column bounds.
     */
    @Test
    fun spreadsColumnsEvenlyAcrossTheFullWidth() {
        composeRule.setContent {
            Box(Modifier.width(360.dp).testTag("hud-host")) {
                Hud(score = 0, level = 1, lines = 0, palette = DuskPalette)
            }
        }
        val host = composeRule.onNodeWithTag("hud-host").fetchSemanticsNode().boundsInRoot
        val score = composeRule.onNodeWithText("SCORE").fetchSemanticsNode().boundsInRoot
        val level = composeRule.onNodeWithText("LEVEL").fetchSemanticsNode().boundsInRoot
        val lines = composeRule.onNodeWithText("LINES").fetchSemanticsNode().boundsInRoot
        val gaps = listOf(
            score.left - host.left,
            level.left - score.right,
            lines.left - level.right,
            host.right - lines.right,
        )
        assertTrue("every gap must be positive, was $gaps", gaps.all { it > 0f })
        assertTrue("gaps must be equal, were $gaps", gaps.max() - gaps.min() <= 1f)
    }

    @Test
    fun showsTheTimeInPlaceOfTheLevel() {
        composeRule.setContent {
            Hud(score = 1234, level = 3, lines = 25, palette = DuskPalette, timeMs = { 61_290 })
        }

        composeRule.onNodeWithText("TIME").assertExists()
        composeRule.onNodeWithText("LEVEL").assertDoesNotExist()
        composeRule.onNodeWithText("3").assertDoesNotExist()
        composeRule.onNodeWithText("SCORE").assertExists()
        composeRule.onNodeWithText("1234").assertExists()
        composeRule.onNodeWithText("LINES").assertExists()
        composeRule.onNodeWithText("25").assertExists()
        assertValueUnderLabel(label = "TIME", value = "1:01.2")
        assertEquals("color of the time", DuskPalette.text, styleOf("1:01.2").color)
        assertEquals("size of the time", 18.sp, styleOf("1:01.2").fontSize)
        assertEquals("font features of the time", "tnum", styleOf("1:01.2").fontFeatureSettings)
    }

    @Test
    fun showsNoTimeWithoutOne() {
        composeRule.setContent { Hud(score = 0, level = 3, lines = 0, palette = DuskPalette) }

        composeRule.onNodeWithText("LEVEL").assertExists()
        composeRule.onNodeWithText("TIME").assertDoesNotExist()
        composeRule.onNodeWithTag(HUD_TIME_TAG).assertDoesNotExist()
    }

    @Test
    fun theTimeFollowsItsSource() {
        var time by mutableLongStateOf(0L)
        composeRule.setContent { Hud(score = 0, level = 1, lines = 0, palette = DuskPalette, timeMs = { time }) }
        composeRule.onNodeWithTag(HUD_TIME_TAG).assertTextEquals("0:00.0")

        composeRule.runOnUiThread { time = 599_999L }
        composeRule.onNodeWithTag(HUD_TIME_TAG).assertTextEquals("9:59.9")

        composeRule.runOnUiThread { time = 600_000L }
        composeRule.onNodeWithTag(HUD_TIME_TAG).assertTextEquals("10:00")
    }

    /**
     * What lies around the HUD, the top bar, the screen and the well, is not drawn again for a new
     * time. The score is the check that the counter sees a text that changes.
     */
    @Test
    fun aNewTimeDrawsNothingAroundTheHud() {
        var time by mutableLongStateOf(61_230L)
        var score by mutableLongStateOf(100L)
        var draws = 0
        composeRule.setContent {
            Box(Modifier.drawBehind { draws++ }) {
                Hud(score = score, level = 1, lines = 0, palette = DuskPalette, timeMs = { time })
            }
        }
        awaitDisplayFrames()
        val before = composeRule.runOnUiThread { draws }
        assertTrue("never drawn", before > 0)

        for (next in listOf(61_330L, 61_430L, 61_530L)) {
            composeRule.runOnUiThread { time = next }
            awaitDisplayFrames()
        }
        composeRule.onNodeWithTag(HUD_TIME_TAG).assertTextEquals("1:01.5")
        assertEquals("draws for a new time", before, composeRule.runOnUiThread { draws })

        composeRule.runOnUiThread { score = 200L }
        awaitDisplayFrames()
        assertTrue("the counter sees no new score", composeRule.runOnUiThread { draws } > before)
    }

    /**
     * 148.dp is the HUD width the top bar leaves on a 384.dp wide phone once the pause button is
     * there (APP.md section 6). The times are the widest of each form.
     */
    @Test
    fun aSprintFitsTheNarrowestTopBarAtEveryFontScale() {
        var fontScale by mutableFloatStateOf(1f)
        var time by mutableLongStateOf(599_999L)
        composeRule.setContent {
            NarrowHud(fontScale) {
                Hud(score = 99_999, level = 1, lines = 40, palette = DuskPalette, timeMs = { time })
            }
        }
        val times = listOf(599_999L to "9:59.9", 600_000L to "10:00", 5_999_999L to "99:59", 59_999_999L to "999:59")

        for (scale in FONT_SCALES) {
            for ((ms, text) in times) {
                composeRule.runOnUiThread {
                    fontScale = scale
                    time = ms
                }
                composeRule.waitForIdle()
                assertFits(values = listOf("99999", text, "40"), middleLabel = "TIME", scale = scale)
            }
        }
    }

    @Test
    fun aMarathonFitsTheNarrowestTopBarAtEveryFontScale() {
        var fontScale by mutableFloatStateOf(1f)
        composeRule.setContent {
            NarrowHud(fontScale) {
                Hud(score = 9_999_999, level = 20, lines = 999, palette = DuskPalette)
            }
        }

        for (scale in FONT_SCALES) {
            composeRule.runOnUiThread { fontScale = scale }
            composeRule.waitForIdle()
            assertFits(values = listOf("9999999", "20", "999"), middleLabel = "LEVEL", scale = scale)
        }
    }

    @Test
    fun largerFontsDoNotEnlargeTheHudAndSmallerOnesShrinkIt() {
        var fontScale by mutableFloatStateOf(1f)
        composeRule.setContent {
            NarrowHud(fontScale) { Hud(score = 99_999, level = 1, lines = 40, palette = DuskPalette) }
        }
        fun sizes(scale: Float): List<IntSize> {
            composeRule.runOnUiThread { fontScale = scale }
            composeRule.waitForIdle()
            return listOf("SCORE", "99999").map { composeRule.onNodeWithText(it).fetchSemanticsNode().size }
        }
        val normal = sizes(1f)

        assertEquals("at font scale 2", normal, sizes(2f))
        sizes(0.85f).zip(normal).forEach { (small, full) ->
            assertTrue("not smaller at 0.85: $small, at 1: $full", small.height < full.height && small.width < full.width)
        }
    }

    /**
     * The window draws a frame only when something in it changed. Here only the time can, so the
     * frames drawn in 100 ms of small steps are the draws of its layer: at most ten a second.
     */
    @Test
    fun smallTimeStepsDrawAtMostTwiceIn100Ms() {
        var time by mutableLongStateOf(7_805L)
        var frames = 0
        lateinit var view: View
        composeRule.setContent {
            view = LocalView.current
            Hud(score = 0, level = 1, lines = 0, palette = DuskPalette, timeMs = { time })
        }
        awaitDisplayFrames()
        composeRule.runOnUiThread { view.viewTreeObserver.addOnDrawListener { frames++ } }
        val texts = mutableListOf(shownTime())

        for (next in 7_815L..7_905L step 10L) {
            composeRule.runOnUiThread { time = next }
            awaitDisplayFrames()
            texts += shownTime()
        }

        assertEquals(listOf("0:07.8", "0:07.9"), texts.distinct())
        val drawn = composeRule.runOnUiThread { frames }
        assertTrue("drew $drawn frames for 100 ms", drawn in 1..2)
    }

    private fun shownTime(): String =
        composeRule.onNodeWithTag(HUD_TIME_TAG).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString("") { it.text }

    /** [content] in the narrowest HUD there is, at [fontScale]. */
    @Composable
    private fun NarrowHud(fontScale: Float, content: @Composable () -> Unit) {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
            Box(Modifier.width(148.dp).testTag("hud-host")) { content() }
        }
    }

    /** The labels and [values] are each on one line and whole, inside "hud-host" and beside each other. */
    private fun assertFits(values: List<String>, middleLabel: String, scale: Float) {
        val host = composeRule.onNodeWithTag("hud-host").fetchSemanticsNode().boundsInRoot
        val labels = listOf("SCORE", middleLabel, "LINES")
        for (value in values + labels) {
            val layout = layoutOf(value)
            assertEquals("line count of $value at $scale", 1, layout.lineCount)
            // Not didOverflowWidth: with softWrap = false the layout result read from semantics
            // reports the full constraint as its paragraph width, so it is true for text that fits.
            val needed = layout.multiParagraph.intrinsics.maxIntrinsicWidth
            val width = composeRule.onNodeWithText(value).fetchSemanticsNode().size.width
            assertTrue("$value is clipped at $scale: needs $needed px, has $width", needed <= width + 1f)
        }
        for (text in values + labels) {
            val node = composeRule.onNodeWithText(text).fetchSemanticsNode()
            val left = node.positionInRoot.x
            val right = left + node.size.width
            assertTrue("$text starts left of the HUD", left >= host.left)
            assertTrue("$text ends right of the HUD at $scale: $right > ${host.right}", right <= host.right)
        }
        val bounds = values.map { composeRule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertTrue("the first two overlap: $bounds", bounds[0].right <= bounds[1].left)
        assertTrue("the last two overlap: $bounds", bounds[1].right <= bounds[2].left)
    }

    /** Waits until a change made before the call has been drawn: two display frames after idle. */
    private fun awaitDisplayFrames() {
        composeRule.waitForIdle()
        val drawn = CountDownLatch(1)
        composeRule.runOnUiThread {
            val choreographer = Choreographer.getInstance()
            choreographer.postFrameCallback { choreographer.postFrameCallback { drawn.countDown() } }
        }
        assertTrue("no display frame", drawn.await(5, TimeUnit.SECONDS))
    }

    /** The value is centered under its label and sits below it. */
    private fun assertValueUnderLabel(label: String, value: String) {
        val labelBounds = composeRule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        val valueBounds = composeRule.onNodeWithText(value).fetchSemanticsNode().boundsInRoot
        assertEquals("$value is not centered under $label", labelBounds.center.x, valueBounds.center.x, 1f)
        assertTrue("$value is not below $label", valueBounds.top >= labelBounds.bottom)
    }

    /** The resolved text style of the node whose text is [text]. */
    private fun styleOf(text: String): TextStyle = layoutOf(text).layoutInput.style

    /** The text layout of the node whose text is [text]. */
    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first()
    }
}
