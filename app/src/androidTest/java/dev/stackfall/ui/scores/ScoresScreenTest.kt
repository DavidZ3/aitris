package dev.stackfall.ui.scores

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.data.DailyResult
import dev.stackfall.data.DailyScore
import dev.stackfall.data.DailyScoreStore
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreRepository
import dev.stackfall.data.HighScoreStore
import dev.stackfall.data.SprintResult
import dev.stackfall.data.SprintTimeStore
import dev.stackfall.data.dataStore
import dev.stackfall.ui.theme.DuskPalette
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * The High scores screen on its own, with a fake store: the empty state, the rows, the date in the
 * device's time zone and the Back button. The time zone is set far from UTC, so a date formatted
 * in UTC shows the wrong day.
 */
class ScoresScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var originalZone: TimeZone

    private class FakeStore(initial: List<HighScore> = emptyList()) : HighScoreStore {
        override val scores = MutableStateFlow(initial)

        override suspend fun submit(score: HighScore): Int? = error("the screen must not submit")
    }

    private class FakeSprintTimes(initial: List<SprintResult> = emptyList()) : SprintTimeStore {
        override val times = MutableStateFlow(initial)

        override suspend fun submit(result: SprintResult): Int? = error("the screen must not submit")
    }

    private class FakeDailyScores(initial: List<DailyScore> = emptyList()) : DailyScoreStore {
        override val scores = MutableStateFlow(initial)

        override suspend fun submit(score: DailyScore): DailyResult = error("the screen must not submit")
    }

    @Before
    fun setZoneAheadOfUtc() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
    }

    @After
    fun restoreZone() {
        TimeZone.setDefault(originalZone)
    }

    private fun epochAt(month: Int, day: Int, hour: Int): Long =
        LocalDateTime.of(2026, month, day, hour, 30)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    /** Three scores whose values all differ, sorted neither by score nor by date. */
    private fun threeScores() = listOf(
        HighScore(score = 4200, level = 4, lines = 31, epochMillis = epochAt(11, 30, 23)),
        HighScore(score = 700, level = 2, lines = 9, epochMillis = epochAt(1, 1, 0)),
        HighScore(score = 3_000_000_000L, level = 12, lines = 115, epochMillis = epochAt(3, 5, 0)),
    )

    private fun tenScores() = (1..10).map {
        HighScore(score = (11 - it) * 100L, level = it, lines = it * 3, epochMillis = epochAt(6, it, 12))
    }

    /** The texts of each composed row, top row first as the semantics tree lists them. */
    private fun rowTexts(): List<List<String>> =
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().map { node ->
            node.config[SemanticsProperties.Text].map { it.text }
        }

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first()
    }

    /**
     * Every line ends inside the text and none is cut off below. Not hasVisualOverflow: it is also true
     * for a text that is narrower than its width limit.
     */
    private fun fits(layout: TextLayoutResult): Boolean =
        !layout.didOverflowHeight &&
            (0 until layout.lineCount).all { layout.getLineRight(it) - layout.getLineLeft(it) <= layout.size.width + 1f }

    private fun cell(text: String): SemanticsNode =
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()

    /** Where the last glyph of [text] ends, which is not the cell's edge unless it is end aligned. */
    private fun glyphRight(text: String): Float {
        val node = cell(text)
        return node.boundsInRoot.left + layoutOf(node).getLineRight(0)
    }

    private fun styleOf(text: String): TextStyle {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first().layoutInput.style
    }

    @Test
    fun emptyListShowsNoScoresYet() {
        composeRule.setContent { ScoresScreen(onBack = {}, store = FakeStore()) }

        composeRule.onNodeWithText("High scores").assertIsDisplayed()
        composeRule.onNodeWithText("No scores yet").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(0)
    }

    @Test
    fun showsNeitherListNorEmptyTextUntilTheStoreEmits() {
        val emissions = MutableSharedFlow<List<HighScore>>(replay = 1, extraBufferCapacity = 2)
        val store = object : HighScoreStore {
            override val scores = emissions

            override suspend fun submit(score: HighScore): Int? = error("the screen must not submit")
        }
        composeRule.setContent { ScoresScreen(onBack = {}, store = store) }
        composeRule.runOnIdle { assertEquals(1, emissions.subscriptionCount.value) }

        composeRule.onNodeWithText("No scores yet").assertDoesNotExist()
        composeRule.onNode(hasScrollAction()).assertDoesNotExist()
        composeRule.onNodeWithText("High scores").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()

        composeRule.runOnIdle { assertTrue(emissions.tryEmit(emptyList())) }
        composeRule.onNodeWithText("No scores yet").assertIsDisplayed()

        composeRule.runOnIdle { assertTrue(emissions.tryEmit(threeScores())) }
        composeRule.onNodeWithText("No scores yet").assertDoesNotExist()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(3)
    }

    @Test
    fun rankTenAndANineDigitScoreStayOnOneLineAt384Dp() {
        val scores = tenScores().map { it.copy(score = 999_999_000L + it.score / 100, lines = it.lines + 100) }
        composeRule.setContent {
            Box(Modifier.size(width = 384.dp, height = 700.dp)) {
                ScoresScreen(onBack = {}, store = FakeStore(scores))
            }
        }

        val cells = composeRule
            .onAllNodes(hasAnyAncestor(hasTestTag(SCORE_ROW_TAG)), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertEquals("five cells in each of ten rows", 50, cells.size)
        cells.forEach { node ->
            val text = node.config[SemanticsProperties.Text].joinToString()
            assertEquals("lines of $text", 1, layoutOf(node).lineCount)
        }
        val last = listOf("10.", "999999001", "L10", "130 lines", "2026-06-10").map { cell(it).boundsInRoot }
        last.zipWithNext().forEach { (left, right) ->
            assertTrue("no gap between columns: $last", left.right < right.left)
        }
    }

    @Test
    fun columnsLineUpBetweenRowsOfDifferentDigitCounts() {
        val scores = listOf(
            HighScore(score = 900, level = 9, lines = 90, epochMillis = epochAt(6, 1, 12)),
            HighScore(score = 125000, level = 10, lines = 100, epochMillis = epochAt(6, 2, 12)),
        )
        composeRule.setContent {
            Box(Modifier.size(width = 384.dp, height = 700.dp)) {
                ScoresScreen(onBack = {}, store = FakeStore(scores))
            }
        }

        listOf("900" to "125000", "L9" to "L10", "90 lines" to "100 lines").forEach { (first, second) ->
            assertEquals("right edge of $first and $second", glyphRight(first), glyphRight(second), 1f)
        }
        listOf("1." to "2.", "2026-06-01" to "2026-06-02").forEach { (first, second) ->
            assertEquals(cell(first).boundsInRoot.left, cell(second).boundsInRoot.left, 1f)
        }
    }

    @Test
    fun doubleFontScaleStillShowsRowsAndBack() {
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                Box(Modifier.size(width = 384.dp, height = 700.dp)) {
                    ScoresScreen(onBack = {}, store = FakeStore(tenScores()))
                }
            }
        }

        assertTrue(composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithText("Back").assertIsDisplayed()
    }

    @Test
    fun rowsShowRankScoreLevelLinesAndLocalDateInStoreOrder() {
        composeRule.setContent { ScoresScreen(onBack = {}, store = FakeStore(threeScores())) }

        assertEquals(
            listOf(
                listOf("1.", "4200", "L4", "31 lines", "2026-11-30"),
                listOf("2.", "700", "L2", "9 lines", "2026-01-01"),
                listOf("3.", "3000000000", "L12", "115 lines", "2026-03-05"),
            ),
            rowTexts(),
        )
        composeRule.onNodeWithText("No scores yet").assertDoesNotExist()
    }

    @Test
    fun rowsAreStackedTopToBottomWithColumnsLeftToRight() {
        composeRule.setContent { ScoresScreen(onBack = {}, store = FakeStore(threeScores())) }

        val rows = composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes()
        assertTrue(rows[0].boundsInRoot.bottom <= rows[1].boundsInRoot.top)
        assertTrue(rows[1].boundsInRoot.bottom <= rows[2].boundsInRoot.top)

        val cells = listOf("1.", "4200", "L4", "31 lines", "2026-11-30").map {
            composeRule.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        }
        cells.zipWithNext().forEach { (left, right) ->
            assertTrue("columns overlap or are out of order: $cells", left.right <= right.left)
        }
    }

    @Test
    fun rowsAppearWhenTheStoreEmitsAfterTheEmptyState() {
        val store = FakeStore()
        composeRule.setContent { ScoresScreen(onBack = {}, store = store) }
        composeRule.onNodeWithText("No scores yet").assertExists()

        store.scores.value = threeScores()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("No scores yet").assertDoesNotExist()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(3)
    }

    @Test
    fun tenRowsScrollToTheLastWhileBackStaysOnScreen() {
        composeRule.setContent {
            Box(Modifier.size(width = 320.dp, height = 280.dp)) {
                ScoresScreen(onBack = {}, store = FakeStore(tenScores()))
            }
        }
        composeRule.onNodeWithText("Back").assertIsDisplayed()

        composeRule.onNode(hasScrollAction()).performScrollToIndex(9)

        composeRule.onNodeWithText("10.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        composeRule.onNodeWithText("High scores").assertIsDisplayed()
    }

    @Test
    fun backCallsOnBackOncePerClick() {
        var backs = 0
        composeRule.setContent { ScoresScreen(onBack = { backs++ }, store = FakeStore(threeScores())) }
        composeRule.runOnIdle { assertEquals(0, backs) }

        composeRule.onNodeWithText("Back").performClick()

        composeRule.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun backCallsOnBackFromTheEmptyState() {
        var backs = 0
        composeRule.setContent { ScoresScreen(onBack = { backs++ }, store = FakeStore()) }

        composeRule.onNodeWithText("Back").performClick()

        composeRule.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun usesDuskColorsAndTitleSize() {
        composeRule.setContent { ScoresScreen(onBack = {}, store = FakeStore()) }

        assertEquals(28.sp, styleOf("High scores").fontSize)
        assertEquals(DuskPalette.text, styleOf("High scores").color)
        assertEquals(DuskPalette.textMuted, styleOf("No scores yet").color)
        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        assertEquals(DuskPalette.background, pixels[1, 1])
    }

    /** Sorted neither by time nor by date, so any sorting of the screen's own shows. */
    private fun threeTimes() = listOf(
        SprintResult(elapsedMs = 61_230, epochMillis = epochAt(11, 30, 23)),
        SprintResult(elapsedMs = 59_999, epochMillis = epochAt(1, 1, 0)),
        SprintResult(elapsedMs = 600_000, epochMillis = epochAt(3, 5, 0)),
    )

    private fun tenTimes() = (1..10).map { SprintResult(elapsedMs = it * 61_000L, epochMillis = epochAt(6, it, 12)) }

    private fun showTabs(
        scores: HighScoreStore = FakeStore(threeScores()),
        sprintTimes: SprintTimeStore = FakeSprintTimes(threeTimes()),
    ) {
        composeRule.setContent { ScoresScreen(onBack = {}, store = scores, sprintTimes = sprintTimes) }
    }

    private fun chooseTab(title: String) {
        composeRule.onNodeWithText(title).performClick()
    }

    @Test
    fun thereAreNoTabsWithoutSprintTimes() {
        composeRule.setContent { ScoresScreen(onBack = {}, store = FakeStore(threeScores())) }

        composeRule.onNodeWithText("Marathon").assertDoesNotExist()
        composeRule.onNodeWithText("Sprint").assertDoesNotExist()
    }

    @Test
    fun opensOnMarathonWithTheTabsUnderTheTitle() {
        val sprintTimes = FakeSprintTimes(threeTimes())
        showTabs(sprintTimes = sprintTimes)

        composeRule.onNodeWithText("Marathon").assertIsSelected()
        composeRule.onNodeWithText("Sprint").assertIsNotSelected()
        composeRule.onNodeWithText("4200", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1:01.23", useUnmergedTree = true).assertDoesNotExist()
        composeRule.runOnIdle { assertEquals("only the chosen tab", 0, sprintTimes.times.subscriptionCount.value) }
        val title = composeRule.onNodeWithText("High scores").fetchSemanticsNode().boundsInRoot
        val tab = composeRule.onNodeWithText("Marathon").fetchSemanticsNode().boundsInRoot
        val row = composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().first().boundsInRoot
        assertTrue(title.bottom <= tab.top && tab.bottom <= row.top)
    }

    @Test
    fun theSprintTabShowsPlaceTimeAndLocalDateInStoreOrder() {
        showTabs()

        chooseTab("Sprint")

        composeRule.onNodeWithText("Sprint").assertIsSelected()
        assertEquals(
            listOf(
                listOf("1.", "1:01.23", "2026-11-30"),
                listOf("2.", "0:59.99", "2026-01-01"),
                listOf("3.", "10:00.00", "2026-03-05"),
            ),
            rowTexts(),
        )
    }

    @Test
    fun anEmptySprintTableSaysNoTimesYet() {
        showTabs(sprintTimes = FakeSprintTimes())

        chooseTab("Sprint")

        composeRule.onNodeWithText("No times yet").assertIsDisplayed()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(0)
        assertEquals(DuskPalette.textMuted, styleOf("No times yet").color)
    }

    @Test
    fun aSprintTableThatHasNotLoadedShowsNeitherRowsNorText() {
        val emissions = MutableSharedFlow<List<SprintResult>>(replay = 1)
        showTabs(
            sprintTimes = object : SprintTimeStore {
                override val times = emissions

                override suspend fun submit(result: SprintResult): Int? = error("the screen must not submit")
            },
        )

        chooseTab("Sprint")

        composeRule.runOnIdle { assertEquals(1, emissions.subscriptionCount.value) }
        composeRule.onNodeWithText("No times yet").assertDoesNotExist()
        composeRule.onNodeWithText("No scores yet").assertDoesNotExist()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(0)

        composeRule.runOnIdle { assertTrue(emissions.tryEmit(emptyList())) }
        composeRule.onNodeWithText("No times yet").assertIsDisplayed()
    }

    @Test
    fun goingBackToMarathonShowsTheScoresAgain() {
        showTabs()

        chooseTab("Sprint")
        chooseTab("Marathon")

        composeRule.onNodeWithText("Marathon").assertIsSelected()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(3)
        composeRule.onNodeWithText("4200", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1:01.23", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun theChosenTabIsKeptWhenTheScreenIsRestored() {
        val tester = StateRestorationTester(composeRule)
        tester.setContent {
            ScoresScreen(onBack = {}, store = FakeStore(threeScores()), sprintTimes = FakeSprintTimes(threeTimes()))
        }
        chooseTab("Sprint")

        tester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Sprint").assertIsSelected()
        composeRule.onNodeWithText("1:01.23", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun tenRowsAndTheTabsFitAt384By700Dp() {
        composeRule.setContent {
            Box(Modifier.size(width = 384.dp, height = 700.dp)) {
                ScoresScreen(onBack = {}, store = FakeStore(tenScores()), sprintTimes = FakeSprintTimes(tenTimes()))
            }
        }

        for (tab in listOf("Marathon", "Sprint")) {
            chooseTab(tab)

            composeRule.onNodeWithText("Marathon").assertIsDisplayed()
            composeRule.onNodeWithText("Sprint").assertIsDisplayed()
            val rows = composeRule.onAllNodesWithTag(SCORE_ROW_TAG)
            rows.assertCountEquals(10)
            for (index in 0 until 10) rows[index].assertIsDisplayed()
            composeRule.onNodeWithText("Back").assertIsDisplayed()
        }
    }

    @Test
    fun doubleFontScaleStillShowsTheTabsSprintRowsAndBack() {
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                Box(Modifier.size(width = 384.dp, height = 700.dp)) {
                    ScoresScreen(onBack = {}, store = FakeStore(), sprintTimes = FakeSprintTimes(tenTimes()))
                }
            }
        }

        chooseTab("Sprint")

        composeRule.onNodeWithText("Marathon").assertIsDisplayed()
        composeRule.onNodeWithText("Sprint").assertIsDisplayed()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG)[0].assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        listOf("1.", "1:01.00", "2026-06-01").forEach { assertEquals("lines of $it", 1, layoutOf(cell(it)).lineCount) }
    }

    private fun twoDays() = listOf(
        DailyScore(epochDay = 20816, score = 12345, lines = 31, level = 4),
        DailyScore(epochDay = 20815, score = 900, lines = 9, level = 1),
    )

    private fun showThreeTabs(daily: DailyScoreStore = FakeDailyScores(twoDays())) {
        composeRule.setContent {
            ScoresScreen(
                onBack = {},
                store = FakeStore(threeScores()),
                sprintTimes = FakeSprintTimes(threeTimes()),
                daily = daily,
            )
        }
    }

    /** The zone of the test is far ahead of UTC: the date of a day must not depend on it. */
    @Test
    fun theDailyTabShowsDateAndScoreNewestDayFirst() {
        showThreeTabs()

        chooseTab("Daily")

        composeRule.onNodeWithText("Daily").assertIsSelected()
        assertEquals(listOf(listOf("2026-12-29", "12345"), listOf("2026-12-28", "900")), rowTexts())
    }

    @Test
    fun anEmptyDailyTableSaysNoDailyGamesYet() {
        showThreeTabs(FakeDailyScores())

        chooseTab("Daily")

        composeRule.onNodeWithText("No daily games yet").assertIsDisplayed()
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(0)
        assertEquals(DuskPalette.textMuted, styleOf("No daily games yet").color)
    }

    @Test
    fun theDailyTabComesAfterSprint() {
        showThreeTabs()

        val tabs = listOf("Marathon", "Sprint", "Daily").map {
            composeRule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot
        }

        tabs.zipWithNext().forEach { (left, right) -> assertTrue("out of order: $tabs", left.right <= right.left) }
    }

    @Test
    fun theDailyTabIsThereWithoutSprintTimes() {
        composeRule.setContent {
            ScoresScreen(onBack = {}, store = FakeStore(threeScores()), daily = FakeDailyScores(twoDays()))
        }

        composeRule.onNodeWithText("Sprint").assertDoesNotExist()
        chooseTab("Daily")

        composeRule.onAllNodesWithTag(SCORE_ROW_TAG).assertCountEquals(2)
    }

    @Test
    fun theThreeTabLabelsEachStayOnOneLineAt384DpAndDoubleFontScale() {
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                Box(Modifier.size(width = 384.dp, height = 700.dp)) {
                    ScoresScreen(
                        onBack = {},
                        store = FakeStore(),
                        sprintTimes = FakeSprintTimes(),
                        daily = FakeDailyScores(),
                    )
                }
            }
        }

        for (label in listOf("Marathon", "Sprint", "Daily")) {
            composeRule.onNodeWithText(label).assertIsDisplayed()
            val layout = layoutOf(cell(label))
            assertEquals("lines of $label", 1, layout.lineCount)
            assertTrue("$label is cut off", fits(layout))
        }
    }

    private val longValues = 99_999_999L

    /**
     * Ten rows each, with long values and one short one to line up with. Sprint and Daily rows with any
     * time or score that play can reach still fit at double font scale, so the first row of each holds the
     * largest the type allows: only that shows whether those two tables shrink.
     */
    private fun showLongValues(fontScale: () -> Float) {
        val scores = (0 until 10).map {
            val score = if (it == 9) 900 else longValues - it
            HighScore(score = score, level = 20, lines = 999 - it, epochMillis = epochAt(11, 20 + it, 12))
        }
        val times = (0 until 10).map {
            val elapsed = when (it) {
                0 -> Long.MAX_VALUE
                9 -> 59_990L
                else -> 59_999_990L - it * 10
            }
            SprintResult(elapsedMs = elapsed, epochMillis = epochAt(11, 20 + it, 12))
        }
        val days = (0 until 10).map {
            val score = when (it) {
                0 -> Long.MAX_VALUE
                9 -> 900L
                else -> longValues - it
            }
            DailyScore(epochDay = 20816L - it, score = score, lines = 31, level = 4)
        }
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale())) {
                Box(Modifier.size(width = 384.dp, height = 700.dp)) {
                    ScoresScreen(
                        onBack = {},
                        store = FakeStore(scores),
                        sprintTimes = FakeSprintTimes(times),
                        daily = FakeDailyScores(days),
                    )
                }
            }
        }
    }

    /** The cells of each composed row, left to right. */
    private fun rowCells(): List<List<SemanticsNode>> =
        composeRule.onAllNodesWithTag(SCORE_ROW_TAG, useUnmergedTree = true).fetchSemanticsNodes().map { it.children }

    private fun textOf(node: SemanticsNode): String = node.config[SemanticsProperties.Text].joinToString("") { it.text }

    /** Every cell is whole on one line, beside its neighbors and inside its row. */
    private fun assertEveryCellFits(cellsPerRow: Int, at: String) {
        val rows = rowCells()
        assertTrue("no rows $at", rows.size >= 5)
        for (row in rows) {
            assertEquals("cells of a row $at", cellsPerRow, row.size)
            for (node in row) {
                val text = textOf(node)
                val layout = layoutOf(node)
                assertEquals("lines of $text $at", 1, layout.lineCount)
                assertEquals("$text is cut short $at", text.length, layout.getLineEnd(0))
                assertTrue("$text is cut off $at", fits(layout))
                val needed = layout.multiParagraph.intrinsics.maxIntrinsicWidth
                assertTrue("$text needs $needed, has ${node.size.width} $at", needed <= node.size.width + 1f)
            }
            row.zipWithNext().forEach { (left, right) ->
                assertTrue(
                    "${textOf(left)} runs into ${textOf(right)} $at",
                    left.positionInRoot.x + left.size.width <= right.positionInRoot.x,
                )
            }
            val last = row.last()
            assertTrue("a row is too wide $at", last.positionInRoot.x + last.size.width <= last.parent!!.boundsInRoot.right + 0.5f)
        }
        // The columns line up, also between a short value and a long one.
        for (column in 0 until cellsPerRow) {
            val lefts = rows.map { it[column].positionInRoot.x }
            assertTrue("column $column $at starts at $lefts", lefts.max() - lefts.min() <= 1f)
            val widths = rows.map { it[column].size.width }
            assertTrue("column $column $at is $widths wide", widths.max() - widths.min() <= 1)
        }
    }

    private fun lineWidth(layout: TextLayoutResult): Float = layout.getLineRight(0) - layout.getLineLeft(0)

    /**
     * How wide [node]'s text is at the table's usual 14.sp. The layout's own style does not tell the
     * size that auto sizing chose, so the widths are compared.
     */
    private fun usualWidth(node: SemanticsNode): Int {
        val input = layoutOf(node).layoutInput
        return TextMeasurer(input.fontFamilyResolver, input.density, input.layoutDirection)
            .measure(textOf(node), input.style.copy(fontSize = 14.sp), softWrap = false, maxLines = 1)
            .size.width
    }

    private val tablesAndCells = listOf("Marathon" to 5, "Sprint" to 3, "Daily" to 2)

    /** One test for each table, so that a failure in one does not hide the others. */
    private fun assertTableFitsAtEveryFontScale(tab: String, cellsPerRow: Int) {
        var fontScale by mutableFloatStateOf(1f)
        showLongValues { fontScale }
        chooseTab(tab)

        for (scale in listOf(1f, 1.3f, 2f)) {
            composeRule.runOnUiThread { fontScale = scale }
            assertEveryCellFits(cellsPerRow, "in $tab at $scale")
        }
    }

    @Test
    fun everyMarathonCellStaysWholeOnOneLineAtEveryFontScale() =
        assertTableFitsAtEveryFontScale("Marathon", cellsPerRow = 5)

    @Test
    fun everySprintCellStaysWholeOnOneLineAtEveryFontScale() =
        assertTableFitsAtEveryFontScale("Sprint", cellsPerRow = 3)

    @Test
    fun everyDailyCellStaysWholeOnOneLineAtEveryFontScale() =
        assertTableFitsAtEveryFontScale("Daily", cellsPerRow = 2)

    @Test
    fun nothingShrinksAtFontScaleOne() {
        showLongValues { 1f }

        for ((tab, _) in tablesAndCells) {
            chooseTab(tab)
            rowCells().flatten().forEach {
                val width = lineWidth(layoutOf(it))
                assertEquals("width of ${textOf(it)} in $tab", usualWidth(it).toFloat(), width, 1f)
            }
        }
    }

    /** Frame by frame: the first frame that shows rows already shows them as they stay. */
    @Test
    fun theRowsFitInTheFirstFrameThatShowsThem() {
        composeRule.mainClock.autoAdvance = false
        showLongValues { 2f }
        var frames = 0
        while (rowCells().isEmpty()) {
            assertTrue("no rows after $frames frames", ++frames <= 10)
            composeRule.mainClock.advanceTimeByFrame()
        }

        fun shown() = rowCells().flatten().map {
            Triple(textOf(it), it.boundsInRoot, lineWidth(layoutOf(it)))
        }
        assertEveryCellFits(cellsPerRow = 5, at = "in the first frame")
        val first = shown()
        composeRule.mainClock.advanceTimeBy(1_000)

        assertEquals(first, shown())
    }

    /** Without a store argument the screen reads the app's own DataStore. */
    @Test
    fun withoutAStoreArgumentShowsTheSavedScores() {
        val dataStore = InstrumentationRegistry.getInstrumentation().targetContext.dataStore
        val key = stringPreferencesKey("high_scores")
        val saved = runBlocking { withTimeout(TIMEOUT_MILLIS) { dataStore.data.first()[key] } }
        try {
            runBlocking {
                withTimeout(TIMEOUT_MILLIS) {
                    dataStore.edit { it.remove(key) }
                    HighScoreRepository(dataStore)
                        .submit(HighScore(score = 86420, level = 7, lines = 64, epochMillis = epochAt(3, 5, 0)))
                }
            }
            composeRule.setContent { ScoresScreen(onBack = {}) }

            composeRule.waitUntil(TIMEOUT_MILLIS) {
                composeRule.onAllNodesWithTag(SCORE_ROW_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(listOf(listOf("1.", "86420", "L7", "64 lines", "2026-03-05")), rowTexts())
        } finally {
            runBlocking {
                withTimeout(TIMEOUT_MILLIS) {
                    dataStore.edit { if (saved == null) it.remove(key) else it[key] = saved }
                }
            }
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
