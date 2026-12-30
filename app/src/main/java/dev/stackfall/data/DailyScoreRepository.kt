package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer

/** [DailyScoreStore] backed by the `daily_scores` key of a Preferences DataStore. */
class DailyScoreRepository(dataStore: DataStore<Preferences>) : DailyScoreStore {

    private val stored =
        JsonPreference(dataStore, "daily_scores", ListSerializer(DailyScore.serializer()), emptyList())

    override val scores: Flow<List<DailyScore>> = stored.values

    override suspend fun submit(score: DailyScore): DailyResult {
        lateinit var result: DailyResult
        stored.update { current ->
            val (updated, outcome) = insertDailyScore(current, score)
            result = outcome
            updated
        }
        return result
    }
}
