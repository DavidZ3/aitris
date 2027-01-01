package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/** [BestTimeStore] backed by the key [name] of a Preferences DataStore. */
class BestTimesRepository<T : TimedResult>(
    dataStore: DataStore<Preferences>,
    name: String,
    serializer: KSerializer<T>,
) : BestTimeStore<T> {

    private val stored = JsonPreference(dataStore, name, ListSerializer(serializer), emptyList())

    override val times: Flow<List<T>> = stored.values

    override suspend fun submit(result: T): Int? {
        var place: Int? = null
        stored.update { current ->
            val (updated, insertedAt) = insertBestTime(current, result)
            place = insertedAt
            updated
        }
        return place
    }
}

/** The Sprint best times, under the key `sprint_times`. */
internal fun sprintTimesRepository(dataStore: DataStore<Preferences>): BestTimeStore<SprintResult> =
    BestTimesRepository(dataStore, "sprint_times", SprintResult.serializer())

/** The Cheese best times, under the key `cheese_times`. */
internal fun cheeseTimesRepository(dataStore: DataStore<Preferences>): BestTimeStore<CheeseResult> =
    BestTimesRepository(dataStore, "cheese_times", CheeseResult.serializer())
