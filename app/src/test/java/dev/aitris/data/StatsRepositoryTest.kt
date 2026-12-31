package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameStats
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

class StatsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun TestScope.newDataStore(): DataStore<Preferences> {
        val file = File(tempFolder.root, "test.preferences_pb")
        return PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
    }

    private val final = Game(GameConfig(seed = 1L)).snapshot().copy(
        score = 800,
        lines = 23,
        elapsedMs = 61_000,
        stats = GameStats(pieces = 55, singles = 6, doubles = 5, triples = 3, quads = 2),
    )

    private val once = LifetimeStats(1, 800, 800, 23, 6, 5, 3, 2, 55, 61_000)

    @Test
    fun aRecordedGameIsStoredAsThatTextUnderTheKey() = runTest {
        val store = newDataStore()

        StatsRepository(store).record(GameMode.MARATHON, final)

        assertEquals(
            """{"gamesPlayed":1,"totalScore":800,"bestScore":800,"totalLines":23,""" +
                """"singles":6,"doubles":5,"triples":3,"quads":2,"totalPieces":55,"totalPlayMs":61000}""",
            store.data.first()[stringPreferencesKey("lifetime_stats")],
        )
    }

    @Test
    fun beforeTheFirstGameEverythingIsZero() = runTest {
        assertEquals(LifetimeStats(), StatsRepository(newDataStore()).stats.first())
    }

    @Test
    fun recordsAddUpAndAreReadByAnotherRepository() = runTest {
        val store = newDataStore()

        StatsRepository(store).record(GameMode.MARATHON, final)
        assertEquals(once, StatsRepository(store).stats.first())

        StatsRepository(store).record(GameMode.ZEN, final.copy(score = 900))
        assertEquals(
            LifetimeStats(2, 1_700, 800, 46, 12, 10, 6, 4, 110, 122_000),
            StatsRepository(store).stats.first(),
        )
    }

    @Test
    fun recordsMadeAtOnceAreAllCounted() = runTest {
        val repository = StatsRepository(newDataStore())

        List(5) { async { repository.record(GameMode.SPRINT, final) } }.awaitAll()

        assertEquals(5, repository.stats.first().gamesPlayed)
        assertEquals(275, repository.stats.first().totalPieces)
    }
}
