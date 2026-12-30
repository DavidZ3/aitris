package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlin.test.assertEquals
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
