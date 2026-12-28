package dev.stackfall.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.data.GameSettings
import dev.stackfall.data.SettingsRepository
import dev.stackfall.data.dataStore
import dev.stackfall.ui.theme.DuskPalette
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The Settings screen on its own, over a DataStore in a temporary file: loading, the four switches,
 * the two sliders, leaving the screen while a write is under way, and the layout.
 */
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** A DataStore whose reads and writes can be held back, and which records the DAS values. */
    private class GatedStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        var readGate = CompletableDeferred(Unit)
        var writeGate = CompletableDeferred(Unit)
        val dasWrites = CopyOnWriteArrayList<Int>()

        override val data: Flow<Preferences> = flow {
            readGate.await()
            emitAll(delegate.data)
        }

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences {
            writeGate.await()
            return delegate.updateData(transform).also { written ->
                written[intPreferencesKey("das_ms")]?.let { dasWrites.add(it) }
            }
        }
    }

    private val job = Job()
    private val file = File(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
        "settings-screen-${System.nanoTime()}.preferences_pb",
    )
    private val fileStore = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(Dispatchers.IO + job),
        produceFile = { file },
    )
    private val store = GatedStore(fileStore)
    private val repository = SettingsRepository(store)
    private val writer = SettingsRepository(fileStore)

    private var shown by mutableStateOf(true)

    @After
    fun deleteStore() {
        runBlocking { withTimeout(TIMEOUT_MILLIS) { job.cancelAndJoin() } }
        file.delete()
    }

    private fun write(block: suspend SettingsRepository.() -> Unit) {
        runBlocking { withTimeout(TIMEOUT_MILLIS) { writer.block() } }
    }

    private fun saved(): GameSettings =
        runBlocking { withTimeout(TIMEOUT_MILLIS) { writer.settings.first() } }

    private fun showScreen() {
        composeRule.setContent {
            if (shown) SettingsScreen(onBack = {}, repository = repository)
        }
    }

    private fun showScreenAt(width: Int, height: Int, fontScale: Float = 1f) {
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                Box(Modifier.size(width = width.dp, height = height.dp)) {
                    SettingsScreen(onBack = {}, repository = repository)
                }
            }
        }
    }

    private fun waitForSaved(expected: GameSettings) {
        composeRule.waitForIdle()
        runCatching { composeRule.waitUntil(TIMEOUT_MILLIS) { saved() == expected } }
        assertEquals(expected, saved())
    }

    private fun row(label: String): SemanticsNodeInteraction = composeRule.onNodeWithText(label)

    private fun slider(tag: String): SemanticsNodeInteraction = composeRule.onNodeWithTag(tag)

    private fun rangeOf(tag: String): ProgressBarRangeInfo =
        slider(tag).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]

    private fun setSlider(tag: String, value: Float) {
        slider(tag).performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        composeRule.waitForIdle()
    }

    private fun bounds(text: String): Rect =
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun switchBounds(label: String): Rect = composeRule
        .onNodeWithTag(switchTag(label), useUnmergedTree = true)
        .fetchSemanticsNode()
        .boundsInRoot

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first()
    }

    private fun assertNoSettingShown() {
        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)
        (SWITCH_LABELS + DAS_LABEL + ARR_LABEL).forEach { row(it).assertDoesNotExist() }
        composeRule.onAllNodesWithText(" ms", substring = true).assertCountEquals(0)
        slider(DAS_SLIDER_TAG).assertDoesNotExist()
        slider(ARR_SLIDER_TAG).assertDoesNotExist()
    }

    @Test
    fun showsNoSettingUntilTheStoredOnesHaveLoaded() {
        write {
            setHaptics(false)
            setDasMs(120)
        }
        store.readGate = CompletableDeferred()
        showScreen()

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        assertNoSettingShown()

        store.readGate.complete(Unit)
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            composeRule.onAllNodesWithText("120 ms").fetchSemanticsNodes().isNotEmpty()
        }
        row("Haptics").assertIsOff()
        row("Sound").assertIsOn()
    }

    @Test
    fun eachSwitchShowsItsOwnStoredSetting() {
        showScreen()
        val setters: List<suspend SettingsRepository.(Boolean) -> Unit> =
            listOf({ setHaptics(it) }, { setSound(it) }, { setMusic(it) }, { setGhost(it) })

        SWITCH_LABELS.forEachIndexed { index, label ->
            write { setters[index](false) }
            composeRule.waitUntil(TIMEOUT_MILLIS) {
                runCatching { row(label).assertIsOff() }.isSuccess
            }
            SWITCH_LABELS.filter { it != label }.forEach { row(it).assertIsOn() }
            write { setters[index](true) }
            composeRule.waitUntil(TIMEOUT_MILLIS) {
                runCatching { row(label).assertIsOn() }.isSuccess
            }
        }
    }

    @Test
    fun showsStoredDelayAndSpeedOnTheirOwnSliders() {
        write {
            setDasMs(120)
            setArrMs(30)
        }
        showScreen()

        composeRule.onNodeWithText("120 ms").assertIsDisplayed()
        composeRule.onNodeWithText("30 ms").assertIsDisplayed()
        assertEquals(120f, rangeOf(DAS_SLIDER_TAG).current, 0.01f)
        assertEquals(30f, rangeOf(ARR_SLIDER_TAG).current, 0.01f)
        assertTrue(bounds(DAS_LABEL).top < bounds("120 ms").bottom)
        assertTrue(bounds("120 ms").bottom <= bounds(ARR_LABEL).top)
        assertTrue(bounds("30 ms").top >= bounds("120 ms").bottom)
    }

    @Test
    fun eachSwitchWritesOnlyItsOwnSetting() {
        showScreen()
        val changes: List<(GameSettings) -> GameSettings> = listOf(
            { it.copy(haptics = false) },
            { it.copy(sound = false) },
            { it.copy(music = false) },
            { it.copy(ghost = false) },
        )

        SWITCH_LABELS.forEachIndexed { index, label ->
            row(label).performClick()
            waitForSaved(changes[index](GameSettings()))
            row(label).assertIsOff()

            composeRule.onNodeWithTag(switchTag(label), useUnmergedTree = true).performClick()
            waitForSaved(GameSettings())
            row(label).assertIsOn()
        }
    }

    @Test
    fun twoTapsBeforeTheFirstWriteHasFinishedEndWhereTheyStarted() {
        showScreen()
        store.writeGate = CompletableDeferred()

        row("Sound").performClick()
        row("Sound").assertIsOff()
        row("Sound").performClick()
        row("Sound").assertIsOn()
        row("Music").performClick()
        store.writeGate.complete(Unit)

        waitForSaved(GameSettings(music = false))
        row("Sound").assertIsOn()
        row("Music").assertIsOff()
    }

    @Test
    fun aTapIsSavedWhenTheScreenIsLeftBeforeTheWriteHasFinished() {
        showScreen()
        store.writeGate = CompletableDeferred()
        row("Ghost piece").performClick()

        shown = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Back").assertDoesNotExist()
        store.writeGate.complete(Unit)

        waitForSaved(GameSettings(ghost = false))
    }

    @Test
    fun aDragIsSavedWhenTheScreenIsLeftWithTheFingerStillDown() {
        showScreen()
        store.writeGate = CompletableDeferred()
        slider(DAS_SLIDER_TAG).performTouchInput {
            down(center)
            moveTo(Offset(width - 1f, centerY))
        }
        composeRule.onNodeWithText("300 ms").assertIsDisplayed()

        shown = false
        composeRule.waitForIdle()
        store.writeGate.complete(Unit)

        waitForSaved(GameSettings(dasMs = 300))
    }

    @Test
    fun slidersCoverTheSpecifiedRangesAndSteps() {
        showScreen()

        val das = rangeOf(DAS_SLIDER_TAG)
        assertEquals(50f..300f, das.range)
        assertEquals(24, das.steps)
        val arr = rangeOf(ARR_SLIDER_TAG)
        assertEquals(0f..100f, arr.range)
        assertEquals(19, arr.steps)
    }

    @Test
    fun delaySliderWritesTheDelayInStepsOfTen() {
        // Keeps the speed label apart from every delay label, whose ranges overlap.
        write { setArrMs(35) }
        showScreen()

        listOf(60f to 60, 173f to 170, 300f to 300, 50f to 50, 287f to 290).forEach { (set, ms) ->
            setSlider(DAS_SLIDER_TAG, set)
            waitForSaved(GameSettings(dasMs = ms, arrMs = 35))
            composeRule.onNodeWithText("$ms ms").assertIsDisplayed()
        }
    }

    @Test
    fun speedSliderWritesTheSpeedInStepsOfFive() {
        showScreen()

        listOf(5f to 5, 37f to 35, 100f to 100, 0f to 0, 98f to 100).forEach { (set, ms) ->
            setSlider(ARR_SLIDER_TAG, set)
            waitForSaved(GameSettings(arrMs = ms))
            composeRule.onNodeWithText("$ms ms").assertIsDisplayed()
        }
    }

    @Test
    fun swipingASliderReachesBothEnds() {
        showScreen()

        slider(DAS_SLIDER_TAG).performTouchInput { swipeRight() }
        waitForSaved(GameSettings(dasMs = 300))
        slider(DAS_SLIDER_TAG).performTouchInput { swipeLeft() }
        waitForSaved(GameSettings(dasMs = 50))
        slider(ARR_SLIDER_TAG).performTouchInput { swipeRight() }
        waitForSaved(GameSettings(dasMs = 50, arrMs = 100))
        slider(ARR_SLIDER_TAG).performTouchInput { swipeLeft() }
        waitForSaved(GameSettings(dasMs = 50, arrMs = 0))
    }

    @Test
    fun draggingASliderSlowlyWritesOnlyValuesOnAStep() {
        showScreen()

        slider(DAS_SLIDER_TAG).performTouchInput {
            down(Offset(1f, centerY))
            repeat(DRAG_MOVES) { moveBy(Offset((width - 2f) / DRAG_MOVES, 0f)) }
            up()
        }

        waitForSaved(GameSettings(dasMs = 300))
        val writes = store.dasWrites.toList()
        assertTrue("expected a write per step on the way: $writes", writes.size > 10)
        assertTrue("off step or out of range: $writes", writes.all { it in 50..300 && it % 10 == 0 })
        assertEquals("a value written twice or out of order", writes.distinct().sorted(), writes)
    }

    @Test
    fun aStoredValueBetweenStepsIsShownAndNotRewritten() {
        write { setDasMs(175) }
        showScreen()

        composeRule.onNodeWithText("175 ms").assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(175, saved().dasMs)
        assertTrue(store.dasWrites.isEmpty())
    }

    @Test
    fun aStoredThemeOfTheRemovedSettingIsIgnored() {
        runBlocking {
            withTimeout(TIMEOUT_MILLIS) {
                fileStore.edit {
                    it[stringPreferencesKey("theme")] = "PAPER"
                    it[booleanPreferencesKey("sound")] = false
                }
            }
        }
        showScreen()

        row("Sound").assertIsOff()
        row("Haptics").assertIsOn()
        composeRule.onNodeWithText("Theme", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun hasNoControlsOrThemeSection() {
        showScreen()
        row("Haptics").assertIsDisplayed()

        listOf("Gestures", "Buttons", "Controls", "Theme").forEach {
            composeRule.onNodeWithText(it, substring = true, ignoreCase = true).assertDoesNotExist()
        }
        composeRule.onAllNodes(isToggleable()).assertCountEquals(4)
    }

    @Test
    fun backCallsOnBackOncePerClickAlsoBeforeLoading() {
        var backs = 0
        store.readGate = CompletableDeferred()
        composeRule.setContent { SettingsScreen(onBack = { backs++ }, repository = repository) }
        composeRule.runOnIdle { assertEquals(0, backs) }

        composeRule.onNodeWithText("Back").performClick()
        composeRule.runOnIdle { assertEquals(1, backs) }

        store.readGate.complete(Unit)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Back").performClick()
        composeRule.runOnIdle { assertEquals(2, backs) }
    }

    @Test
    fun rowsAreInOrderAndLineUpAt384Dp() {
        showScreenAt(width = 384, height = 700)

        val labels = (SWITCH_LABELS + DAS_LABEL + ARR_LABEL).map { bounds(it) }
        labels.forEach { assertEquals("label left edges: $labels", labels[0].left, it.left, 1f) }
        labels.zipWithNext().forEach { (above, below) ->
            assertTrue("rows out of order: $labels", above.bottom <= below.top)
        }

        val switches = SWITCH_LABELS.map { switchBounds(it) }
        val values = listOf(bounds("170 ms"), bounds("50 ms"))
        (switches + values).forEach {
            assertEquals("right edges: $switches $values", switches[0].right, it.right, 1f)
        }
        SWITCH_LABELS.forEachIndexed { index, label ->
            assertEquals("centre of $label", labels[index].center.y, switches[index].center.y, 1f)
        }
        val das = slider(DAS_SLIDER_TAG).fetchSemanticsNode().boundsInRoot
        val arr = slider(ARR_SLIDER_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(das.left, arr.left, 1f)
        assertEquals(das.right, arr.right, 1f)
        assertEquals(labels[0].left, das.left, 1f)
        assertEquals(switches[0].right, das.right, 1f)
        (SWITCH_LABELS + DAS_LABEL + ARR_LABEL + "170 ms" + "50 ms").forEach {
            assertEquals("lines of $it", 1, layoutOf(it).lineCount)
        }
    }

    @Test
    fun aShortScreenWithLargeFontScrollsWhileBackStaysOnScreen() {
        showScreenAt(width = 320, height = 320, fontScale = 2f)
        composeRule.onNodeWithText("Back").assertIsDisplayed()

        slider(ARR_SLIDER_TAG).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("50 ms").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
    }

    @Test
    fun usesDuskColors() {
        showScreen()

        assertEquals(DuskPalette.text, layoutOf("Settings").layoutInput.style.color)
        assertEquals(DuskPalette.text, layoutOf("Haptics").layoutInput.style.color)
        assertEquals(DuskPalette.textMuted, layoutOf("170 ms").layoutInput.style.color)
        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        assertEquals(DuskPalette.background, pixels[1, 1])
    }

    /** Without a repository argument the screen reads and writes the app's own DataStore. */
    @Test
    fun withoutARepositoryArgumentUsesTheSavedSettings() {
        val dataStore = InstrumentationRegistry.getInstrumentation().targetContext.dataStore
        val app = SettingsRepository(dataStore)
        val before = runBlocking { withTimeout(TIMEOUT_MILLIS) { dataStore.data.first() } }
        val dasKey = intPreferencesKey("das_ms")
        val hapticsKey = booleanPreferencesKey("haptics")
        try {
            runBlocking {
                withTimeout(TIMEOUT_MILLIS) {
                    app.setDasMs(230)
                    app.setHaptics(false)
                }
            }
            composeRule.setContent { SettingsScreen(onBack = {}) }
            composeRule.waitUntil(TIMEOUT_MILLIS) {
                composeRule.onAllNodesWithText("230 ms").fetchSemanticsNodes().isNotEmpty()
            }
            row("Haptics").assertIsOff().performClick()

            composeRule.waitUntil(TIMEOUT_MILLIS) {
                runBlocking { withTimeout(TIMEOUT_MILLIS) { app.settings.first() } }.haptics
            }
        } finally {
            runBlocking {
                withTimeout(TIMEOUT_MILLIS) {
                    dataStore.edit { preferences ->
                        val das = before[dasKey]
                        val haptics = before[hapticsKey]
                        if (das == null) preferences.remove(dasKey) else preferences[dasKey] = das
                        if (haptics == null) {
                            preferences.remove(hapticsKey)
                        } else {
                            preferences[hapticsKey] = haptics
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
        const val DRAG_MOVES = 60
        const val DAS_LABEL = "Auto-repeat delay (DAS)"
        const val ARR_LABEL = "Auto-repeat speed (ARR)"
        val SWITCH_LABELS = listOf("Haptics", "Sound", "Music", "Ghost piece")
    }
}
