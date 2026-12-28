package dev.stackfall.ui.settings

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
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.data.GameSettings
import dev.stackfall.data.SettingsRepository
import dev.stackfall.data.dataStore
import dev.stackfall.ui.theme.DuskPalette
import java.io.File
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
 * leaving the screen while a write is under way, and the layout.
 */
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** A DataStore whose reads and writes can be held back. */
    private class GatedStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        var readGate = CompletableDeferred(Unit)
        var writeGate = CompletableDeferred(Unit)

        override val data: Flow<Preferences> = flow {
            readGate.await()
            emitAll(delegate.data)
        }

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences {
            writeGate.await()
            return delegate.updateData(transform)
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
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            composeRule.onAllNodesWithText("Haptics").fetchSemanticsNodes().isNotEmpty()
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
            composeRule.waitUntil(TIMEOUT_MILLIS) {
                composeRule.onAllNodesWithText("Haptics").fetchSemanticsNodes().isNotEmpty()
            }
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
    }
}
