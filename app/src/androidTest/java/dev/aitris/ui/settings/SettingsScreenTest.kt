package dev.aitris.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.platform.app.InstrumentationRegistry
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.data.SettingsRepository
import dev.aitris.data.appPreferencesDataStore
import dev.aitris.data.dataStore
import dev.aitris.input.SwipeSensitivity
import dev.aitris.input.SwipeSensitivity.HIGH
import dev.aitris.input.SwipeSensitivity.LOW
import dev.aitris.input.SwipeSensitivity.NORMAL
import dev.aitris.ui.theme.DuskPalette
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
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

/** Declared like the app's DataStore, over a file that a test can damage first. */
private val Context.damagedStore by appPreferencesDataStore(DAMAGED_STORE_NAME)
private const val DAMAGED_STORE_NAME = "settings-screen-damaged"

/**
 * The Settings screen on its own, over a DataStore in a temporary file: loading, the four switches,
 * the sensitivity options, the places of the next pieces, leaving the screen while a write is under way, failed writes, and the layout.
 */
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** A DataStore whose reads and writes can be held back, and whose writes can fail. */
    private class GatedStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        var readGate = CompletableDeferred(Unit)
        var holdWrites = false
        var failWrites = false

        /** The held writes, oldest first. Completing one with false makes it fail. */
        val held = CopyOnWriteArrayList<CompletableDeferred<Boolean>>()

        /** The number of writes that have been stored. */
        val storedWrites = AtomicInteger()

        override val data: Flow<Preferences> = flow {
            readGate.await()
            emitAll(delegate.data)
        }

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences {
            val succeeds = if (holdWrites) {
                CompletableDeferred<Boolean>().also { held.add(it) }.await()
            } else {
                !failWrites
            }
            if (!succeeds) throw IOException("the write fails")
            return delegate.updateData(transform).also { storedWrites.incrementAndGet() }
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

    private fun labelOf(level: SwipeSensitivity): String = SENSITIVITY_LABELS[level.ordinal]

    private fun assertSelected(level: SwipeSensitivity) {
        SwipeSensitivity.entries.forEach {
            if (it == level) row(labelOf(it)).assertIsSelected() else row(labelOf(it)).assertIsNotSelected()
        }
    }

    private fun assertSelected(place: NextPieces) {
        NextPieces.entries.forEach {
            val option = row(PLACE_LABELS[it.ordinal])
            if (it == place) option.assertIsSelected() else option.assertIsNotSelected()
        }
    }

    private fun showScreen() {
        composeRule.setContent {
            if (shown) SettingsScreen(onBack = {}, repository = repository)
        }
        if (store.readGate.isCompleted) waitForSwitches()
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
        waitForSwitches()
    }

    /**
     * Waits until the four switches are there. The settings load on an IO thread, which Compose
     * idling does not wait for.
     */
    private fun waitForSwitches() {
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            composeRule.onAllNodes(isToggleable()).fetchSemanticsNodes().size == SWITCH_LABELS.size
        }
    }

    private fun assertShown(expected: GameSettings) {
        val values = listOf(expected.haptics, expected.sound, expected.music, expected.ghost)
        SWITCH_LABELS.zip(values).forEach { (label, on) ->
            if (on) row(label).assertIsOn() else row(label).assertIsOff()
        }
        assertSelected(expected.swipeSensitivity)
        assertSelected(expected.nextPieces)
    }

    /**
     * Waits until the switches show [expected]. A write can be in the file before the screen has
     * been told that it ended.
     */
    private fun waitForShown(expected: GameSettings) {
        runCatching {
            composeRule.waitUntil(TIMEOUT_MILLIS) { runCatching { assertShown(expected) }.isSuccess }
        }
        assertShown(expected)
    }

    private fun waitForSaved(expected: GameSettings) {
        composeRule.waitForIdle()
        runCatching { composeRule.waitUntil(TIMEOUT_MILLIS) { saved() == expected } }
        assertEquals(expected, saved())
    }

    private fun finishWrite(index: Int, succeeds: Boolean = true) {
        composeRule.waitForIdle()
        store.held[index].complete(succeeds)
        composeRule.waitForIdle()
    }

    private fun row(label: String): SemanticsNodeInteraction = composeRule.onNodeWithText(label)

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
        SWITCH_LABELS.forEach { row(it).assertDoesNotExist() }
        (SENSITIVITY_LABELS + PLACE_LABELS + "Swipe sensitivity" + "Next pieces").forEach { row(it).assertDoesNotExist() }
        composeRule.onAllNodes(isSelectable()).assertCountEquals(0)
    }

    @Test
    fun showsNoSettingUntilTheStoredOnesHaveLoaded() {
        write {
            setHaptics(false)
        }
        store.readGate = CompletableDeferred()
        showScreen()

        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
        assertNoSettingShown()

        store.readGate.complete(Unit)
        waitForSwitches()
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
            waitForShown(changes[index](GameSettings()))

            composeRule.onNodeWithTag(switchTag(label), useUnmergedTree = true).performClick()
            waitForSaved(GameSettings())
            waitForShown(GameSettings())
        }
    }

    @Test
    fun theStoredSensitivityIsTheSelectedOption() {
        showScreen()
        assertSelected(NORMAL)
        for (level in listOf(HIGH, LOW, NORMAL)) {
            write { setSwipeSensitivity(level) }
            waitForShown(GameSettings(swipeSensitivity = level))
        }
    }

    @Test
    fun choosingEachSensitivityWritesItAndNothingElse() {
        write { setSound(false) }
        showScreen()
        for (level in listOf(HIGH, LOW, NORMAL)) {
            row(labelOf(level)).performScrollTo().performClick()
            waitForSaved(GameSettings(sound = false, swipeSensitivity = level))
            waitForShown(GameSettings(sound = false, swipeSensitivity = level))
        }
    }

    @Test
    fun theSensitivityOptionsAreRadioButtonsInOneGroup() {
        showScreen()

        composeRule.onAllNodes(isSelectable()).assertCountEquals(6)
        val namedGroup = keyIsDefined(SemanticsProperties.SelectableGroup) and hasContentDescription("Swipe sensitivity")
        composeRule.onAllNodes(isSelectable() and hasAnyAncestor(namedGroup)).assertCountEquals(3)
        SENSITIVITY_LABELS.forEach {
            row(it).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        }
    }

    @Test
    fun theStoredPlaceOfTheNextPiecesIsTheSelectedOption() {
        showScreen()
        assertSelected(NextPieces.RIGHT)
        for (place in listOf(NextPieces.LEFT, NextPieces.TOP, NextPieces.RIGHT)) {
            write { setNextPieces(place) }
            waitForShown(GameSettings(nextPieces = place))
        }
    }

    @Test
    fun choosingEachPlaceOfTheNextPiecesWritesItAndNothingElse() {
        write { setSound(false) }
        showScreen()
        for (place in listOf(NextPieces.TOP, NextPieces.LEFT, NextPieces.RIGHT)) {
            row(PLACE_LABELS[place.ordinal]).performScrollTo().performClick()
            waitForSaved(GameSettings(sound = false, nextPieces = place))
            waitForShown(GameSettings(sound = false, nextPieces = place))
        }
    }

    @Test
    fun thePlacesOfTheNextPiecesAreRadioButtonsInTheirOwnGroup() {
        showScreen()

        val group = keyIsDefined(SemanticsProperties.SelectableGroup) and hasContentDescription("Next pieces")
        composeRule.onAllNodes(isSelectable() and hasAnyAncestor(group)).assertCountEquals(3)
        PLACE_LABELS.forEach {
            row(it).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        }
    }

    @Test
    fun aFailedSensitivityWriteShowsTheStoredOptionAgain() {
        showScreen()
        store.holdWrites = true
        row("High").performScrollTo().performClick()
        row("High").assertIsSelected()

        finishWrite(0, succeeds = false)

        waitForShown(GameSettings())
        assertEquals(GameSettings(), saved())
    }

    @Test
    fun theSensitivityOptionsShareALineBelowTheGhostSwitchAt384Dp() {
        showScreenAt(width = 384, height = 700)

        val title = bounds("Swipe sensitivity")
        assertTrue("above the ghost switch", bounds("Ghost piece").bottom <= title.top)
        val options = SENSITIVITY_LABELS.map { bounds(it) }
        options.forEach {
            assertTrue("not below the title: $options", title.bottom <= it.top)
            assertEquals("not on one line: $options", options[0].top, it.top, 1f)
        }
        options.zipWithNext().forEach { (left, right) ->
            assertTrue("out of order: $options", left.right <= right.left)
        }
        SENSITIVITY_LABELS.forEach { assertEquals("lines of $it", 1, layoutOf(it).lineCount) }
    }

    @Test
    fun twoTapsBeforeTheFirstWriteHasFinishedEndWhereTheyStarted() {
        showScreen()
        store.holdWrites = true

        row("Sound").performClick()
        row("Sound").assertIsOff()
        row("Sound").performClick()
        row("Sound").assertIsOn()
        row("Music").performClick()
        (0..2).forEach { finishWrite(it) }

        waitForSaved(GameSettings(music = false))
        waitForShown(GameSettings(music = false))
    }

    @Test
    fun aTapIsSavedWhenTheScreenIsLeftBeforeTheWriteHasFinished() {
        showScreen()
        store.holdWrites = true
        row("Ghost piece").performClick()

        shown = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Back").assertDoesNotExist()
        finishWrite(0)

        waitForSaved(GameSettings(ghost = false))
    }

    @Test
    fun aSecondSwitchTappedBeforeTheFirstWriteHasFinishedKeepsTheFirst() {
        showScreen()
        store.holdWrites = true

        row("Sound").performClick()
        row("Music").performClick()
        row("Sound").assertIsOff()
        row("Music").assertIsOff()
        finishWrite(0)
        composeRule.waitUntil(TIMEOUT_MILLIS) { store.storedWrites.get() == 1 }
        composeRule.waitForIdle()
        row("Music").assertIsOff()
        finishWrite(1)

        waitForSaved(GameSettings(sound = false, music = false))
        waitForShown(GameSettings(sound = false, music = false))
    }

    @Test
    fun aFailedWriteShowsTheStoredValueAgainAndTheNextTapWorks() {
        showScreen()
        store.failWrites = true

        row("Sound").performClick()
        composeRule.waitForIdle()
        row("Sound").assertIsOn()
        assertEquals(GameSettings(), saved())

        store.failWrites = false
        row("Sound").performClick()
        waitForSaved(GameSettings(sound = false))
        waitForShown(GameSettings(sound = false))
    }

    @Test
    fun anOlderFailureLeavesANewerTapOnAnotherSwitchShown() {
        showScreen()
        store.holdWrites = true
        row("Sound").performClick()
        row("Music").performClick()

        finishWrite(0, succeeds = false)
        row("Music").assertIsOff()
        finishWrite(1)

        waitForSaved(GameSettings(music = false))
        waitForShown(GameSettings(music = false))
    }

    @Test
    fun anOlderFailureLeavesANewerTapOnTheSameSwitchShown() {
        showScreen()
        store.holdWrites = true
        repeat(3) { row("Sound").performClick() }

        finishWrite(0, succeeds = false)
        row("Sound").assertIsOff()
        finishWrite(1)
        finishWrite(2)

        waitForSaved(GameSettings(sound = false))
        waitForShown(GameSettings(sound = false))
    }

    @Test
    fun aNewerFailureAfterAStoredTapShowsWhatWasStored() {
        showScreen()
        store.holdWrites = true
        row("Sound").performClick()
        row("Music").performClick()

        finishWrite(0)
        waitForSaved(GameSettings(sound = false))
        finishWrite(1, succeeds = false)

        waitForShown(GameSettings(sound = false))
        assertEquals(GameSettings(sound = false), saved())
    }

    @Test
    fun aTapIsSavedAfterADamagedSettingsFileIsReplacedOnLoad() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val damaged = context.preferencesDataStoreFile(DAMAGED_STORE_NAME)
        damaged.parentFile?.mkdirs()
        damaged.writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03))
        try {
            val overDamaged = SettingsRepository(context.damagedStore)
            composeRule.setContent { SettingsScreen(onBack = {}, repository = overDamaged) }

            waitForSwitches()
            row("Sound").assertIsOn().performClick()

            composeRule.waitUntil(TIMEOUT_MILLIS) {
                val read = runBlocking { withTimeout(TIMEOUT_MILLIS) { overDamaged.settings.first() } }
                read == GameSettings(sound = false)
            }
            waitForShown(GameSettings(sound = false))
        } finally {
            damaged.delete()
        }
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
    fun hasNoSlidersAndNoControlsOrThemeSection() {
        showScreen()
        row("Haptics").assertIsDisplayed()

        listOf("Gestures", "Buttons", "Controls", "Theme", "Auto-repeat", "DAS", "ARR").forEach {
            composeRule.onNodeWithText(it, substring = true, ignoreCase = true).assertDoesNotExist()
        }
        composeRule.onAllNodes(isToggleable()).assertCountEquals(4)
        composeRule.onAllNodes(keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assertCountEquals(0)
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

        val labels = SWITCH_LABELS.map { bounds(it) }
        labels.forEach { assertEquals("label left edges: $labels", labels[0].left, it.left, 1f) }
        labels.zipWithNext().forEach { (above, below) ->
            assertTrue("rows out of order: $labels", above.bottom <= below.top)
        }
        val switches = SWITCH_LABELS.map { switchBounds(it) }
        switches.forEach {
            assertEquals("right edges: $switches", switches[0].right, it.right, 1f)
        }
        SWITCH_LABELS.forEachIndexed { index, label ->
            assertTrue("$label runs into its switch", labels[index].right <= switches[index].left)
            assertEquals("centre of $label", labels[index].center.y, switches[index].center.y, 1f)
            assertEquals("lines of $label", 1, layoutOf(label).lineCount)
        }
    }

    @Test
    fun aShortScreenWithLargeFontScrollsWhileBackStaysOnScreen() {
        showScreenAt(width = 320, height = 320, fontScale = 2f)
        composeRule.onNodeWithText("Back").assertIsDisplayed()

        row("Ghost piece").performScrollTo().assertIsDisplayed()
        SENSITIVITY_LABELS.forEach { row(it).performScrollTo().assertIsDisplayed() }

        composeRule.onNodeWithText("Back").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
    }

    @Test
    fun usesDuskColors() {
        showScreen()

        assertEquals(DuskPalette.text, layoutOf("Settings").layoutInput.style.color)
        assertEquals(DuskPalette.text, layoutOf("Haptics").layoutInput.style.color)
        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        assertEquals(DuskPalette.background, pixels[1, 1])
    }

    /** Without a repository argument the screen reads and writes the app's own DataStore. */
    @Test
    fun withoutARepositoryArgumentUsesTheSavedSettings() {
        val dataStore = InstrumentationRegistry.getInstrumentation().targetContext.dataStore
        val app = SettingsRepository(dataStore)
        val before = runBlocking { withTimeout(TIMEOUT_MILLIS) { dataStore.data.first() } }
        val musicKey = booleanPreferencesKey("music")
        val hapticsKey = booleanPreferencesKey("haptics")
        try {
            runBlocking {
                withTimeout(TIMEOUT_MILLIS) {
                    app.setMusic(true)
                    app.setHaptics(false)
                }
            }
            composeRule.setContent { SettingsScreen(onBack = {}) }
            waitForSwitches()
            row("Haptics").assertIsOff().performClick()

            composeRule.waitUntil(TIMEOUT_MILLIS) {
                runBlocking { withTimeout(TIMEOUT_MILLIS) { app.settings.first() } }.haptics
            }
        } finally {
            runBlocking {
                withTimeout(TIMEOUT_MILLIS) {
                    dataStore.edit { preferences ->
                        val music = before[musicKey]
                        val haptics = before[hapticsKey]
                        if (music == null) {
                            preferences.remove(musicKey)
                        } else {
                            preferences[musicKey] = music
                        }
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
        val SWITCH_LABELS = listOf("Haptics", "Sound", "Music", "Ghost piece")
        val SENSITIVITY_LABELS = listOf("Low", "Normal", "High")
        val PLACE_LABELS = listOf("Left", "Right", "Top")
    }
}
