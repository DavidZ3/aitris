package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DailyScoreRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val key = stringPreferencesKey("daily_scores")

    private fun TestScope.newDataStore(): DataStore<Preferences> {
        val file = File(tempFolder.root, "test.preferences_pb")
        return PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
    }

    @Test
    fun aSubmittedScoreIsStoredAsThatTextAndReadBack() = runTest {
        val store = newDataStore()
        val score = DailyScore(epochDay = 20816, score = 12345, lines = 31, level = 4)

        val result = DailyScoreRepository(store).submit(score)

        assertEquals(DailyResult(best = 12345, isNewBest = true), result)
        assertEquals("""[{"epochDay":20816,"score":12345,"lines":31,"level":4}]""", store.data.first()[key])
        assertEquals(listOf(score), DailyScoreRepository(store).scores.first())
    }

    /** Damaged data: a day that no date stands for would crash the table that shows it. */
    @Test
    fun aStoredDayThatIsNoDateIsDroppedWhenRead() = runTest {
        val store = newDataStore()
        val first = LocalDate.MIN.toEpochDay()
        val last = LocalDate.MAX.toEpochDay()
        val days = listOf(Long.MAX_VALUE, last + 1, last, 20816, first, first - 1, Long.MIN_VALUE)
        store.edit { preferences ->
            preferences[key] = days.joinToString(",", "[", "]") { """{"epochDay":$it,"score":1,"lines":0,"level":1}""" }
        }
        val repository = DailyScoreRepository(store)

        assertEquals(listOf(last, 20816, first), repository.scores.first().map { it.epochDay })

        repository.submit(DailyScore(20817, 5, lines = 0, level = 1))
        assertEquals(listOf(last, 20817, 20816, first), repository.scores.first().map { it.epochDay })
        assertFalse(store.data.first()[key].orEmpty().contains("${Long.MAX_VALUE}"))
    }

    @Test
    fun aScoreThatIsNotABestAnswersWithTheStoredOneAndWritesNothing() = runTest {
        val store = newDataStore()
        val repository = DailyScoreRepository(store)
        repository.submit(DailyScore(20816, 20_000, lines = 40, level = 5))
        val before = store.data.first()[key]

        val result = repository.submit(DailyScore(20816, 12345, lines = 31, level = 4))

        assertEquals(DailyResult(best = 20_000, isNewBest = false), result)
        assertEquals(before, store.data.first()[key])
    }
}
