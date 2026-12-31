package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import java.time.temporal.ChronoField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer

/**
 * [DailyScoreStore] backed by the `daily_scores` key of a Preferences DataStore. A stored day that no
 * date stands for, which only damaged data holds, is dropped when read.
 */
class DailyScoreRepository(dataStore: DataStore<Preferences>) : DailyScoreStore {

    private val stored =
        JsonPreference(dataStore, "daily_scores", ListSerializer(DailyScore.serializer()), emptyList())

    override val scores: Flow<List<DailyScore>> = stored.values.map { it.onDates() }

    override suspend fun submit(score: DailyScore): DailyResult {
        lateinit var result: DailyResult
        stored.update { current ->
            val (updated, outcome) = insertDailyScore(current.onDates(), score)
            result = outcome
            updated
        }
        return result
    }
}

private fun List<DailyScore>.onDates() = filter { ChronoField.EPOCH_DAY.range().isValidValue(it.epochDay) }
