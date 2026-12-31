package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlin.test.assertEquals
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SprintTimesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val key = stringPreferencesKey("sprint_times")

    private fun TestScope.newDataStore(): DataStore<Preferences> {
        val file = File(tempFolder.root, "test.preferences_pb")
        return PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
    }

    @Test
    fun theStoredTextDecodesToItsResult() = runTest {
        val store = newDataStore()
        store.edit { it[key] = """[{"elapsedMs":61230,"epochMillis":1700000000000}]""" }

        val times = SprintTimesRepository(store).times.first()

        assertEquals(listOf(SprintResult(61_230, 1_700_000_000_000)), times)
    }

    /** A later build may store more; an older one installed over it must not lose the table. */
    @Test
    fun anUnknownFieldIsIgnoredAndItsEntrySurvivesASubmit() = runTest {
        val store = newDataStore()
        store.edit { it[key] = """[{"elapsedMs":61230,"epochMillis":1700000000000,"later":1}]""" }
        val repository = SprintTimesRepository(store)
        val old = SprintResult(61_230, 1_700_000_000_000)

        assertEquals(listOf(old), repository.times.first())
        assertEquals(2, repository.submit(SprintResult(70_000, 1_700_000_000_001)))

        assertEquals(listOf(old, SprintResult(70_000, 1_700_000_000_001)), repository.times.first())
    }

    @Test
    fun aSubmittedResultIsStoredAsThatText() = runTest {
        val store = newDataStore()

        val place = SprintTimesRepository(store).submit(SprintResult(61_230, 1_700_000_000_000))

        assertEquals(1, place)
        assertEquals("""[{"elapsedMs":61230,"epochMillis":1700000000000}]""", store.data.first()[key])
    }

    @Test
    fun concurrentSubmitsAreAllStoredWithPlacesThatFit() = runTest {
        val repository = SprintTimesRepository(newDataStore())

        // In this order: 300; 100 above it; 500 last; 200 between 100 and 300; 400 before 500.
        val places = listOf(300L, 100L, 500L, 200L, 400L)
            .mapIndexed { i, ms -> async { repository.submit(SprintResult(ms, i + 1L)) } }
            .awaitAll()

        assertEquals(listOf(1, 1, 3, 2, 4), places)
        assertEquals(listOf(100L, 200L, 300L, 400L, 500L), repository.times.first().map { it.elapsedMs })
    }

    @Test
    fun aTimeOutsideTheTableReturnsNullAndWritesNothing() = runTest {
        val store = newDataStore()
        val repository = SprintTimesRepository(store)
        repeat(10) { repository.submit(SprintResult((it + 1) * 100L, 1)) }
        val before = store.data.first()[key]

        assertEquals(null, repository.submit(SprintResult(2_000, 2)))

        assertEquals(before, store.data.first()[key])
    }
}
