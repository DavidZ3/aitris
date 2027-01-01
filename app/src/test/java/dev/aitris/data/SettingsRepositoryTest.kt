package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.aitris.input.SwipeSensitivity
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun TestScope.newStore(scope: CoroutineScope = backgroundScope): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempFolder.root, "test.preferences_pb") },
        )

    @Test
    fun freshStoreEmitsDefaultSettings() = runTest {
        val repository = SettingsRepository(newStore())
        assertEquals(GameSettings(), repository.settings.first())
    }

    @Test
    fun eachSetterChangesOnlyItsOwnField() = runTest {
        val repository = SettingsRepository(newStore())
        var expected = GameSettings()

        repository.setHaptics(false)
        expected = expected.copy(haptics = false)
        assertEquals(expected, repository.settings.first())

        repository.setSound(false)
        expected = expected.copy(sound = false)
        assertEquals(expected, repository.settings.first())

        repository.setGhost(false)
        expected = expected.copy(ghost = false)
        assertEquals(expected, repository.settings.first())

        repository.setMusic(false)
        expected = expected.copy(music = false)
        assertEquals(expected, repository.settings.first())

        repository.setNextPieces(NextPieces.LEFT)
        expected = expected.copy(nextPieces = NextPieces.LEFT)
        assertEquals(expected, repository.settings.first())
    }

    @Test
    fun everySensitivityComesBackAsStored() = runTest {
        val repository = SettingsRepository(newStore())
        for (level in listOf(SwipeSensitivity.HIGH, SwipeSensitivity.LOW, SwipeSensitivity.NORMAL)) {
            repository.setSwipeSensitivity(level)
            assertEquals(GameSettings(swipeSensitivity = level), repository.settings.first())
        }
    }

    @Test
    fun theSensitivityIsStoredAsItsNameUnderItsKey() = runTest {
        val store = newStore()
        SettingsRepository(store).setSwipeSensitivity(SwipeSensitivity.HIGH)
        assertEquals("HIGH", store.data.first()[stringPreferencesKey("swipe_sensitivity")])
    }

    @Test
    fun theStartLevelIsStoredAsAnIntUnderItsKeyAndComesBack() = runTest {
        val store = newStore()
        val repository = SettingsRepository(store)
        for (level in listOf(20, 7, 1)) {
            repository.setStartLevel(level)
            assertEquals(level, store.data.first()[intPreferencesKey("start_level")])
            assertEquals(GameSettings(startLevel = level), repository.settings.first())
        }
    }

    @Test
    fun theNextPiecesStandRightByDefault() = runTest {
        assertEquals(NextPieces.RIGHT, SettingsRepository(newStore()).settings.first().nextPieces)
    }

    @Test
    fun theNextPiecesAreStoredByNameUnderTheirKeyAndComeBack() = runTest {
        val store = newStore()
        val repository = SettingsRepository(store)
        for ((place, name) in listOf(NextPieces.LEFT to "LEFT", NextPieces.TOP to "TOP", NextPieces.RIGHT to "RIGHT")) {
            repository.setNextPieces(place)
            assertEquals(name, store.data.first()[stringPreferencesKey("next_pieces")])
            assertEquals(GameSettings(nextPieces = place), repository.settings.first())
        }
    }

    @Test
    fun anUnknownPlaceOfTheNextPiecesReadsAsRight() = runTest {
        val store = newStore()
        val repository = SettingsRepository(store)
        for (stored in listOf("left", "Top", "BOTTOM", "")) {
            store.edit { it[stringPreferencesKey("next_pieces")] = stored }
            assertEquals(GameSettings(), repository.settings.first())
        }
        store.edit {
            it.remove(stringPreferencesKey("next_pieces"))
            it[intPreferencesKey("next_pieces")] = 2
        }
        assertEquals(GameSettings(), repository.settings.first())
    }

    @Test
    fun unreadableFileEmitsDefaultSettingsInsteadOfThrowing() = runTest {
        File(tempFolder.root, "test.preferences_pb").writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03))
        val repository = SettingsRepository(newStore())
        assertEquals(GameSettings(), repository.settings.first())
    }

    @Test
    fun theAppsCorruptionHandlerMakesADamagedFileWritableAgain() = runTest {
        val file = File(tempFolder.root, "test.preferences_pb")
        file.writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03))
        val writerJob = Job()
        val writerStore = PreferenceDataStoreFactory.create(
            corruptionHandler = replaceCorruptedPreferences,
            scope = CoroutineScope(StandardTestDispatcher(testScheduler) + writerJob),
            produceFile = { file },
        )
        val writer = SettingsRepository(writerStore)

        assertEquals(GameSettings(), writer.settings.first())
        writer.setSound(false)
        writerJob.cancelAndJoin()

        val reader = SettingsRepository(newStore())
        assertEquals(GameSettings(sound = false), reader.settings.first())
    }

    @Test
    fun failureThatIsNotIOExceptionIsNotSwallowed() = runTest {
        val failingStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IllegalStateException("boom") }

            override suspend fun updateData(
                transform: suspend (t: Preferences) -> Preferences,
            ): Preferences = throw UnsupportedOperationException("not used")
        }
        assertFailsWith<IllegalStateException> { SettingsRepository(failingStore).settings.first() }
    }

    @Test
    fun valuesWrittenByOneRepositoryArePersistedToTheSameFile() = runTest {
        val writerJob = Job()
        val writerScope = CoroutineScope(StandardTestDispatcher(testScheduler) + writerJob)
        val writer = SettingsRepository(newStore(writerScope))
        writer.setMusic(false)
        writer.setGhost(false)
        writerJob.cancelAndJoin()

        val reader = SettingsRepository(newStore())
        assertEquals(
            GameSettings(music = false, ghost = false),
            reader.settings.first(),
        )
    }
}
