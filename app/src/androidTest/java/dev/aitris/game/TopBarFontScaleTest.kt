package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.DuskPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val FONT_SCALES = listOf(1f, 1.3f, 2f)

/** 384.dp of screen less the 8.dp padding on each side (APP.md section 6). */
private val BAR_WIDTH = 368.dp

/** 320.dp and 360.dp of screen, as with a larger "Screen zoom", less the same padding. */
private val NARROW_BAR_WIDTHS = listOf(304.dp, 344.dp)

/** The owner's phone: 1080 px at 2.8125 px per dp, less 23 px of padding on each side. */
private const val OWNER_DENSITY = 2.8125f
private const val OWNER_BAR_PX = 1034

/** The whole top bar at the system's font scales and on narrow screens. */
class TopBarFontScaleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var fontScale by mutableFloatStateOf(1f)
    private var barWidth by mutableStateOf(BAR_WIDTH)
    private var densityOverride by mutableStateOf<Float?>(null)
    private var pauses = 0

    /** The labels, the values and the pause sign of one kind of game. */
    private class Bar(val state: TopBarState, val elapsedMs: Long, val texts: List<String>)

    private val marathon = Bar(
        state(score = 9_999_999, level = 20, lines = 999),
        elapsedMs = 0,
        texts = listOf("HOLD", "SCORE", "9999999", "LEVEL", "20", "LINES", "999", "NEXT", "II"),
    )

    private val sprint = Bar(
        state(score = 99_999, level = 1, lines = 0, linesLeft = 40),
        elapsedMs = 59_999_999,
        texts = listOf("HOLD", "SCORE", "99999", "TIME", "999:59", "LEFT", "40", "NEXT", "II"),
    )

    /** One more digit than a Sprint has left. */
    private val cheese = Bar(
        state(score = 99_999, level = 1, lines = 0, linesLeft = 100),
        elapsedMs = 59_999_999,
        texts = listOf("HOLD", "SCORE", "99999", "TIME", "999:59", "LEFT", "100", "NEXT", "II"),
    )

    private fun state(score: Long, level: Int, lines: Int, linesLeft: Int? = null) = TopBarState(
        hold = PieceType.I,
        holdAvailable = true,
        next = listOf(PieceType.O, PieceType.T, PieceType.S),
        score = score,
        level = level,
        lines = lines,
        linesLeft = linesLeft,
    )

    private fun show(bar: Bar) {
        composeRule.setContent {
            val density = densityOverride ?: LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                Box(Modifier.width(barWidth).height(TOP_BAR_HEIGHT).testTag("host")) {
                    TopBar(
                        bar.state,
                        DuskPalette,
                        Modifier.fillMaxSize(),
                        elapsedMs = { bar.elapsedMs },
                        onPause = { pauses++ },
                    )
                }
            }
        }
    }

    private fun setScale(scale: Float) {
        composeRule.runOnUiThread { fontScale = scale }
        composeRule.waitForIdle()
    }

    private fun node(text: String): SemanticsNode =
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first()
    }

    private val longMarathon = Bar(
        state(score = 9_999_999, level = 20, lines = 999),
        elapsedMs = 0,
        texts = marathon.texts,
    )

    private val longSprint = Bar(
        state(score = 999_999, level = 1, lines = 0, linesLeft = 40),
        elapsedMs = 600_000,
        texts = listOf("HOLD", "SCORE", "999999", "TIME", "10:00", "LEFT", "40", "NEXT", "II"),
    )

    private val longCheese = Bar(
        state(score = 999_999, level = 1, lines = 0, linesLeft = 100),
        elapsedMs = 59_999_999,
        texts = listOf("HOLD", "SCORE", "999999", "TIME", "999:59", "LEFT", "100", "NEXT", "II"),
    )

    /** Where [node] is drawn, with every scaling above it. */
    private fun drawn(node: SemanticsNode): Rect {
        val coordinates = node.layoutInfo.coordinates
        val end = Offset(node.size.width.toFloat(), node.size.height.toFloat())
        return Rect(coordinates.localToRoot(Offset.Zero), coordinates.localToRoot(end))
    }

    private fun tagged(tag: String): SemanticsNode =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()

    private fun assertFitsWhenNarrow(bar: Bar) {
        show(bar)
        val tags = listOf("holdPreview", "next0", "next1", "next2", "pauseButton")
        for (width in NARROW_BAR_WIDTHS) {
            composeRule.runOnUiThread { barWidth = width }
            for (scale in listOf(1f, 1.3f)) {
                setScale(scale)
                val at = "in $width at $scale"
                val host = drawn(composeRule.onNodeWithTag("host").fetchSemanticsNode())
                for (text in bar.texts) {
                    val node = node(text)
                    val layout = layoutOf(node)
                    val needed = layout.multiParagraph.intrinsics.maxIntrinsicWidth
                    assertTrue("$text is clipped $at: needs $needed, has ${node.size.width}", needed <= node.size.width + 1f)
                    assertTrue("$text is cut off below $at", !layout.didOverflowHeight)
                }
                val rects = bar.texts.filter { it != "II" }.map { it to drawn(node(it)) } + tags.map { it to drawn(tagged(it)) }
                // A scaled bar must fill the height, not float at the top of it.
                listOf("holdPreview", "next0", "next1", "next2").forEach {
                    assertEquals("bottom of $it $at", host.bottom, drawn(tagged(it)).bottom, 1f)
                }
                rects.forEachIndexed { index, (name, rect) ->
                    val inside = rect.left >= host.left - 0.5f && rect.right <= host.right + 0.5f &&
                        rect.top >= host.top - 0.5f && rect.bottom <= host.bottom + 0.5f
                    assertTrue("$name leaves the bar $at: $rect in $host", inside)
                    rects.drop(index + 1).forEach { (other, second) ->
                        assertTrue("$name and $other overlap $at: $rect, $second", !rect.overlaps(second))
                    }
                }
            }
        }
    }

    @Test
    fun aMarathonBarFitsOnANarrowScreen() = assertFitsWhenNarrow(longMarathon)

    @Test
    fun aSprintBarFitsOnANarrowScreen() = assertFitsWhenNarrow(longSprint)

    @Test
    fun aCheeseBarFitsOnANarrowScreen() = assertFitsWhenNarrow(longCheese)

    @Test
    fun pauseKeepsItsTouchTargetOnANarrowScreen() {
        show(longCheese)
        for (width in NARROW_BAR_WIDTHS) {
            composeRule.runOnUiThread { barWidth = width }
            composeRule.waitForIdle()
            val button = tagged("pauseButton")
            val least = with(composeRule.density) { 48.dp.toPx() }
            val touch = button.touchBoundsInRoot
            assertTrue("touched width in $width: ${touch.width}", touch.width >= least - 0.5f)
            assertTrue("touched height in $width: ${touch.height}", touch.height >= least - 0.5f)

            val before = pauses
            composeRule.onNodeWithTag("pauseButton").performTouchInput {
                click(Offset(-3.dp.toPx(), centerY))
            }
            composeRule.runOnIdle { assertEquals("taps beside the button in $width", before + 1, pauses) }
        }
    }

    @Test
    fun theBarOfTheOwnersPhoneIsNotScaled() {
        densityOverride = OWNER_DENSITY
        barWidth = (OWNER_BAR_PX / OWNER_DENSITY).dp
        show(longCheese)

        assertEquals(OWNER_BAR_PX, composeRule.onNodeWithTag("host").fetchSemanticsNode().size.width)
        for (text in longCheese.texts) {
            val node = node(text)
            assertEquals("width of $text", node.size.width.toFloat(), drawn(node).width, 0.01f)
        }
    }

    /** Where everything with a text or a preview tag lies, for comparing two font scales. */
    private fun places(bar: Bar): List<Pair<String, Rect>> =
        bar.texts.map { it to node(it).boundsInRoot } +
            listOf("holdPreview", "next0", "next1", "next2", "pauseButton").map {
                it to composeRule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            }

    private fun assertEveryTextFits(bar: Bar) {
        show(bar)
        val host = composeRule.onNodeWithTag("host").fetchSemanticsNode().boundsInRoot
        for (scale in FONT_SCALES) {
            setScale(scale)
            for (text in bar.texts) {
                val node = node(text)
                val layout = layoutOf(node)
                assertEquals("line count of $text at $scale", 1, layout.lineCount)
                assertEquals("$text is cut short at $scale", text.length, layout.getLineEnd(0))
                // Not the line width: with softWrap = false the line reports the whole constraint.
                val needed = layout.multiParagraph.intrinsics.maxIntrinsicWidth
                assertTrue("$text is clipped at $scale: needs $needed, has ${node.size.width}", needed <= node.size.width + 1f)
                assertTrue("$text is cut off below at $scale", !layout.didOverflowHeight)
                val left = node.positionInRoot.x
                val top = node.positionInRoot.y
                assertTrue("$text leaves the bar sideways at $scale", left >= host.left && left + node.size.width <= host.right)
                assertTrue("$text leaves the bar at $scale", top >= host.top && top + node.size.height <= host.bottom)
            }
        }
    }

    @Test
    fun everyTextOfAMarathonBarFitsAtEveryFontScale() = assertEveryTextFits(marathon)

    @Test
    fun everyTextOfASprintBarFitsAtEveryFontScale() = assertEveryTextFits(sprint)

    @Test
    fun everyTextOfACheeseBarFitsAtEveryFontScale() = assertEveryTextFits(cheese)

    private fun assertNothingGrows(bar: Bar) {
        show(bar)
        val normal = places(bar)
        for (scale in FONT_SCALES.drop(1)) {
            setScale(scale)
            assertEquals("at font scale $scale", normal, places(bar))
        }
    }

    @Test
    fun largerFontsChangeNothingInAMarathonBar() = assertNothingGrows(marathon)

    @Test
    fun largerFontsChangeNothingInASprintBar() = assertNothingGrows(sprint)

    @Test
    fun smallerFontsStillShrinkEveryText() {
        show(marathon)
        val normal = marathon.texts.map { node(it).size }

        setScale(0.85f)

        marathon.texts.zip(normal).forEach { (text, full) ->
            val small = node(text).size
            assertTrue("$text is not smaller at 0.85: $small, at 1: $full", small.width < full.width)
        }
    }
}
