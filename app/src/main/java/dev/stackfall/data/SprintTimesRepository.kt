package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer

/** [SprintTimeStore] backed by the `sprint_times` key of a Preferences DataStore. */
class SprintTimesRepository(dataStore: DataStore<Preferences>) : SprintTimeStore {

    private val stored =
        JsonPreference(dataStore, "sprint_times", ListSerializer(SprintResult.serializer()), emptyList())

    override val times: Flow<List<SprintResult>> = stored.values

    override suspend fun submit(result: SprintResult): Int? {
        var place: Int? = null
        stored.update { current ->
            val (updated, insertedAt) = insertSprintResult(current, result)
            place = insertedAt
            updated
        }
        return place
    }
}
