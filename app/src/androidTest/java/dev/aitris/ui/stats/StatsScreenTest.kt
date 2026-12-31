package dev.stackfall.ui.stats

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.stackfall.data.LifetimeStats
import dev.stackfall.data.StatsStore
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The Statistics screen on its own, with a fake store. */
class StatsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private class FakeStore(override val stats: Flow<LifetimeStats>) : StatsStore {
        constructor(value: LifetimeStats) : this(MutableStateFlow(value))

        override suspend fun record(mode: GameMode, final: GameSnapshot) = error("the screen must not record")
    }

    private val allDifferent = LifetimeStats(
        gamesPlayed = 11,
        totalScore = 222_222,
        bestScore = 33_333,
        totalLines = 444,
        singles = 55,
        doubles = 66,
        triples = 77,
        quads = 88,
        totalPieces = 1_125,
        totalPlayMs = 900_000,
    )

    private val huge = LifetimeStats(
        gamesPlayed = Int.MAX_VALUE,
        totalScore = 999_999_999_999,
        bestScore = 888_888_888_888,
        totalLines = Int.MAX_VALUE - 1,
        singles = Int.MAX_VALUE - 2,
        doubles = Int.MAX_VALUE - 3,
        triples = Int.MAX_VALUE - 4,
        quads = Int.MAX_VALUE - 5,
        totalPieces = Int.MAX_VALUE - 6,
        totalPlayMs = 3_599_999_999,
    )

    /** Label and value of each row, top row first as the semantics tree lists them. */
    private fun rowTexts(): List<List<String>> =
        composeRule.onAllNodesWithTag(STATS_ROW_TAG).fetchSemanticsNodes().map { node ->
            node.config[SemanticsProperties.Text].map { it.text }
        }

    private fun node(text: String): SemanticsNode =
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node(text).config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first()
    }

    private fun boundsOf(text: String): Rect = composeRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    private fun right(node: SemanticsNode): Float = node.positionInRoot.x + node.size.width

    /**
     * Every line ends inside the text and none is cut off below. Not hasVisualOverflow: it is also true
     * for a text that is narrower than its width limit.
     */
    private fun fits(layout: TextLayoutResult): Boolean =
        !layout.didOverflowHeight && (0 until layout.lineCount).all { layout.getLineRight(it) - layout.getLineLeft(it) <= layout.size.width + 1f }

    private fun show(store: StatsStore, onBack: () -> Unit = {}) {
        composeRule.setContent { StatsScreen(onBack = onBack, store = store) }
    }

    @Test
    fun eachLabelStandsWithItsValueInOrder() {
        show(FakeStore(allDifferent))

        composeRule.onNodeWithText("Statistics").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        assertEquals(
            listOf(
                listOf("Games played", "11"),
                listOf("Best score", "33333"),
                listOf("Total score", "222222"),
                listOf("Lines", "444"),
                listOf("Singles", "55"),
                listOf("Doubles", "66"),
                listOf("Triples", "77"),
                listOf("Quads", "88"),
                listOf("Pieces", "1125"),
                listOf("Play time", "15 min"),
                listOf("Pieces per second", "1.25"),
            ),
            rowTexts(),
        )
        assertTrue(node("Games played").boundsInRoot.right <= node("11").boundsInRoot.left)
    }

    @Test
    fun theEmptyRecordShowsZerosAndADash() {
        show(FakeStore(LifetimeStats()))

        assertEquals(
            listOf("0", "0", "0", "0", "0", "0", "0", "0", "0", "0 min", "-"),
            rowTexts().map { it[1] },
        )
    }

    @Test
    fun noRowsUntilTheStoreHasAnswered() {
        val emissions = MutableSharedFlow<LifetimeStats>(replay = 1)
        show(FakeStore(emissions))

        composeRule.runOnIdle { assertEquals(1, emissions.subscriptionCount.value) }
        composeRule.onAllNodesWithTag(STATS_ROW_TAG).assertCountEquals(0)
        composeRule.onNodeWithText("Statistics").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        val title = boundsOf("Statistics")
        val back = boundsOf("Back")

        composeRule.runOnIdle { assertTrue(emissions.tryEmit(allDifferent)) }
        composeRule.onAllNodesWithTag(STATS_ROW_TAG).assertCountEquals(11)
        // Nothing moves when the rows arrive.
        assertEquals("title", title, boundsOf("Statistics"))
        assertEquals("Back", back, boundsOf("Back"))
    }

    @Test
    fun backCallsOnBackOncePerClick() {
        var backs = 0
        show(FakeStore(allDifferent), onBack = { backs++ })

        composeRule.onNodeWithText("Back").performClick()

        composeRule.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun longNumbersFitAt384DpWithDoubleFontScaleAndTheLastRowScrollsIntoView() {
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                Box(Modifier.size(width = 384.dp, height = 640.dp)) {
                    StatsScreen(onBack = {}, store = FakeStore(huge))
                }
            }
        }

        composeRule.onNodeWithText("Back").assertIsDisplayed()
        val rows = rowTexts()
        assertEquals(11, rows.size)
        val screenRight = composeRule.onAllNodesWithTag(STATS_ROW_TAG).fetchSemanticsNodes()[0].boundsInRoot.right
        for ((label, value) in rows) {
            assertEquals("lines of $value", 1, layoutOf(value).lineCount)
            assertTrue("$value is cut off", fits(layoutOf(value)))
            assertTrue("$label is cut off", fits(layoutOf(label)))
            // Positions and sizes, not bounds: those of a row scrolled out of view are empty.
            assertTrue("$label runs into $value", right(node(label)) <= node(value).positionInRoot.x + 0.5f)
            assertEquals("right edge of $value", screenRight, right(node(value)), 1f)
            // A label may wrap, but only between words.
            val layout = layoutOf(label)
            for (line in 0 until layout.lineCount - 1) {
                assertEquals("$label breaks inside a word", ' ', label[layout.getLineEnd(line) - 1])
            }
        }

        composeRule.onNodeWithText("Pieces per second", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        composeRule.onNodeWithText("Statistics").assertIsDisplayed()
    }
}
