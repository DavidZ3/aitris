package dev.aitris.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.aitris.engine.GameMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** [AppGraph.loadBest]: the one value the side layout shows as BEST, for each mode. */
class LoadBestTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun TestScope.newGraph(): AppGraph {
        val file = File(tempFolder.root, "best.preferences_pb")
        return AppGraph(PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file }))
    }

    @Test
    fun thereIsNoneWhileNothingIsStored() = runTest {
        val graph = newGraph()

        for (mode in GameMode.entries) assertNull(graph.loadBest(mode), mode.name)
    }

    @Test
    fun eachModeReadsTheBestOfItsOwnTableAndZenNone() = runTest {
        val graph = newGraph()
        // The best of each table is stored first, so that the last one stored is not it.
        graph.highScores.submit(HighScore(5_000L, 4, 31, 1L))
        graph.highScores.submit(HighScore(100L, 1, 2, 2L))
        graph.sprintTimes.submit(SprintResult(61_000L, 1L))
        graph.sprintTimes.submit(SprintResult(99_000L, 2L))
        graph.cheeseTimes.submit(CheeseResult(72_000L, 250, 1L))
        graph.cheeseTimes.submit(CheeseResult(88_000L, 300, 2L))

        assertEquals(5_000L, graph.loadBest(GameMode.MARATHON))
        assertEquals(61_000L, graph.loadBest(GameMode.SPRINT))
        assertEquals(72_000L, graph.loadBest(GameMode.CHEESE))
        assertNull(graph.loadBest(GameMode.ZEN))
    }
}
