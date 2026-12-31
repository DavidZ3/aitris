package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import kotlinx.coroutines.flow.Flow

/** [StatsStore] backed by the `lifetime_stats` key of a Preferences DataStore. */
class StatsRepository(dataStore: DataStore<Preferences>) : StatsStore {

    private val stored = JsonPreference(dataStore, "lifetime_stats", LifetimeStats.serializer(), LifetimeStats())

    override val stats: Flow<LifetimeStats> = stored.values

    override suspend fun record(mode: GameMode, final: GameSnapshot) = stored.update { it.plus(mode, final) }
}
