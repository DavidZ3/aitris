package dev.stackfall.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class StoredGameRecordsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Notes each submit, then waits for [gate] and throws [failure] if they are set. */
    private class FakeStore(
        var rank: Int? = 1,
        var gate: CompletableDeferred<Unit>? = null,
        var failure: Throwable? = null,
    ) : HighScoreStore {
        val submitted = mutableListOf<HighScore>()
        override val scores = MutableStateFlow(emptyList<HighScore>())

        override suspend fun submit(score: HighScore): Int? {
            submitted += score
            gate?.await()
            failure?.let { throw it }
            return rank
        }
    }

    /** Notes each submit, then throws [failure] if it is set. */
    private class FakeSprintTimes(
        var place: Int? = 1,
        var failure: Throwable? = null,
    ) : SprintTimeStore {
        val submitted = mutableListOf<SprintResult>()
        override val times = MutableStateFlow(emptyList<SprintResult>())

        override suspend fun submit(result: SprintResult): Int? {
            submitted += result
            failure?.let { throw it }
            return place
        }
    }

    /** Notes each game, then waits for [gate] and throws [failure] if they are set. */
    private class FakeStats(
        var gate: CompletableDeferred<Unit>? = null,
        var failure: Throwable? = null,
    ) : StatsStore {
        val recorded = mutableListOf<Pair<GameMode, GameSnapshot>>()
        override val stats = MutableStateFlow(LifetimeStats())

        override suspend fun record(mode: GameMode, final: GameSnapshot) {
            recorded += mode to final
            gate?.await()
            failure?.let { throw it }
        }
    }

    private val marathon = GameConfig(seed = 1L)
    private val sprint = GameConfig(seed = 1L, mode = GameMode.SPRINT)

    private fun final(score: Long = 1234L) =
        Game(marathon).snapshot().copy(score = score, level = 4, lines = 31)

    private suspend fun GameRecords.marathonOver(score: Long = 1234L) =
        onGameOver(marathon, final(score), GameOverReason.BLOCK_OUT)

    @Test
    fun aMarathonGameSubmitsItsResultAtTheTimeOfNowAndReturnsTheRank() = runTest {
        val store = FakeStore(rank = 4)
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats(), now = { 987_654L })

        val summary = records.marathonOver()

        assertEquals(listOf(HighScore(score = 1234L, level = 4, lines = 31, epochMillis = 987_654L)), store.submitted)
        assertEquals(GameOverSummary.Score(4), summary)
    }

    @Test
    fun aMarathonGameOutsideTheTableHasAScoreWithoutARank() = runTest {
        val records = StoredGameRecords(FakeStore(rank = null), FakeSprintTimes(), FakeStats())

        assertEquals(GameOverSummary.Score(null), records.marathonOver())
    }

    @Test
    fun aMarathonGameThatLocksOutSubmitsItsResultToo() = runTest {
        val store = FakeStore(rank = 3)
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats(), now = { 987_654L })

        val summary = records.onGameOver(marathon, final(), GameOverReason.LOCK_OUT)

        assertEquals(listOf(HighScore(score = 1234L, level = 4, lines = 31, epochMillis = 987_654L)), store.submitted)
        assertEquals(GameOverSummary.Score(3), summary)
    }

    @Test
    fun eachRecordIsStampedWithTheTimeAtWhichItIsMade() = runTest {
        val store = FakeStore()
        var time = 1L
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats(), now = { time })

        time = 100L
        records.marathonOver()
        time = 200L
        records.marathonOver()

        assertEquals(listOf(100L, 200L), store.submitted.map { it.epochMillis })
    }

    @Test
    fun byDefaultARecordIsStampedWithTheSystemClock() = runTest {
        val store = FakeStore()
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats())
        val before = System.currentTimeMillis()

        records.marathonOver()

        assertTrue(store.submitted.single().epochMillis in before..System.currentTimeMillis())
    }

    private fun finalSprint() = Game(sprint).snapshot().copy(elapsedMs = 61_230L, lines = 40)

    @Test
    fun aSprintThatReachesItsGoalSubmitsItsTimeAndReturnsThePlace() = runTest {
        val store = FakeStore()
        val sprintTimes = FakeSprintTimes(place = 3)
        val records = StoredGameRecords(store, sprintTimes, FakeStats(), now = { 987_654L })

        val summary = records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

        assertEquals(GameOverSummary.SprintPlace(3), summary)
        assertEquals(listOf(SprintResult(61_230L, 987_654L)), sprintTimes.submitted)
        assertEquals(emptyList(), store.submitted)
    }

    @Test
    fun aSprintTimeOutsideTheTableHasNoPlace() = runTest {
        val records = StoredGameRecords(FakeStore(), FakeSprintTimes(place = null), FakeStats())

        val summary = records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

        assertEquals(GameOverSummary.SprintPlace(null), summary)
    }

    @Test
    fun aSprintThatTopsOutSubmitsNothing() = runTest {
        for (reason in listOf(GameOverReason.BLOCK_OUT, GameOverReason.LOCK_OUT)) {
            val store = FakeStore()
            val sprintTimes = FakeSprintTimes()

            val summary = StoredGameRecords(store, sprintTimes, FakeStats()).onGameOver(sprint, finalSprint(), reason)

            assertEquals(GameOverSummary.None, summary)
            assertEquals(emptyList(), store.submitted)
            assertEquals(emptyList(), sprintTimes.submitted)
        }
    }

    @Test
    fun aMarathonGameDoesNotTouchTheSprintTimes() = runTest {
        for (reason in GameOverReason.entries) {
            val sprintTimes = FakeSprintTimes()

            StoredGameRecords(FakeStore(), sprintTimes, FakeStats()).onGameOver(marathon, final(), reason)

            assertEquals(emptyList(), sprintTimes.submitted)
        }
    }

    @Test
    fun aFailedSprintWriteGivesNoSummaryAndTheNextCallStillWorks() = runTest {
        val sprintTimes = FakeSprintTimes(place = 2, failure = IOException("disk full"))
        val records = StoredGameRecords(FakeStore(), sprintTimes, FakeStats())

        assertEquals(GameOverSummary.None, records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED))

        sprintTimes.failure = null
        assertEquals(
            GameOverSummary.SprintPlace(2),
            records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED),
        )
    }

    @Test
    fun aZenGameSubmitsNothing() = runTest {
        val store = FakeStore()
        val zen = GameConfig(seed = 1L, mode = GameMode.ZEN)

        val sprintTimes = FakeSprintTimes()

        val summary = StoredGameRecords(store, sprintTimes, FakeStats()).onGameOver(zen, final(), GameOverReason.BLOCK_OUT)

        assertEquals(GameOverSummary.None, summary)
        assertEquals(emptyList(), store.submitted)
        assertEquals(emptyList(), sprintTimes.submitted)
    }

    @Test
    fun callsWaitForTheWriteBeforeThemAndTakeEffectInOrder() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = FakeStore(gate = gate)
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats())

        val first = async { records.marathonOver(score = 1L) }
        val second = async { records.marathonOver(score = 2L) }
        val third = async { records.onGameOver(sprint, final(), GameOverReason.BLOCK_OUT) }
        runCurrent()

        assertEquals(listOf(1L), store.submitted.map { it.score })
        assertTrue(!second.isCompleted && !third.isCompleted)

        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(1L, 2L), store.submitted.map { it.score })
        assertTrue(first.isCompleted && second.isCompleted && third.isCompleted)
    }

    @Test
    fun aFailedWriteGivesNoSummaryAndTheNextCallStillWorks() = runTest {
        val store = FakeStore(rank = 2, failure = IOException("disk full"))
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats())

        assertEquals(GameOverSummary.None, records.marathonOver())

        store.failure = null
        assertEquals(GameOverSummary.Score(2), records.marathonOver())
    }

    @Test
    fun otherFailuresPropagateAndTheNextCallStillWorks() = runTest {
        val store = FakeStore(rank = 2, failure = IllegalStateException("bug"))
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats())

        val failure = assertFailsWith<IllegalStateException> { records.marathonOver() }
        assertEquals("bug", failure.message)

        store.failure = null
        assertEquals(GameOverSummary.Score(2), records.marathonOver())
    }

    @Test
    fun theRecordsOfAnAppGraphWriteIntoItsOwnTableWithItsClock() = runTest {
        val file = File(tempFolder.root, "graph.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        val graph = AppGraph(dataStore, now = { 555L })

        val summary = graph.records.marathonOver()

        assertEquals(GameOverSummary.Score(1), summary)
        assertEquals(listOf(HighScore(1234L, 4, 31, 555L)), graph.highScores.scores.first())
        assertEquals(listOf(HighScore(1234L, 4, 31, 555L)), HighScoreRepository(dataStore).scores.first())

        graph.records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

        assertEquals(listOf(SprintResult(61_230L, 555L)), graph.sprintTimes.times.first())
        assertEquals(listOf(SprintResult(61_230L, 555L)), SprintTimesRepository(dataStore).times.first())

        assertEquals(2, graph.stats.stats.first().gamesPlayed)
        assertEquals(2, StatsRepository(dataStore).stats.first().gamesPlayed)
    }

    @Test
    fun everyFinishedGameOfEveryModeIsCountedOnce() = runTest {
        for (mode in GameMode.entries) {
            for (reason in GameOverReason.entries) {
                val stats = FakeStats()
                val config = GameConfig(seed = 1L, mode = mode)
                val final = final()

                StoredGameRecords(FakeStore(), FakeSprintTimes(), stats).onGameOver(config, final, reason)

                assertEquals(listOf(mode to final), stats.recorded, "$mode $reason")
            }
        }
    }

    @Test
    fun aScoreThatCannotBeWrittenStillCountsTheGame() = runTest {
        val stats = FakeStats()
        val records = StoredGameRecords(FakeStore(failure = IOException("disk full")), FakeSprintTimes(), stats)

        assertEquals(GameOverSummary.None, records.marathonOver())

        assertEquals(1, stats.recorded.size)
    }

    @Test
    fun aSprintTimeThatCannotBeWrittenStillCountsTheGame() = runTest {
        val stats = FakeStats()
        val sprintTimes = FakeSprintTimes(failure = IOException("disk full"))
        val records = StoredGameRecords(FakeStore(), sprintTimes, stats)

        records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

        assertEquals(1, stats.recorded.size)
    }

    @Test
    fun aScoreWriteThatFailsAfterSuspendingStillCountsTheGame() = runTest {
        val gate = CompletableDeferred<Unit>()
        val stats = FakeStats()
        val store = FakeStore(gate = gate, failure = IOException("disk full"))
        val records = StoredGameRecords(store, FakeSprintTimes(), stats)

        val summary = async { records.marathonOver() }
        runCurrent()
        gate.complete(Unit)

        assertEquals(GameOverSummary.None, summary.await())
        assertEquals(1, stats.recorded.size)
    }

    @Test
    fun statisticsThatCannotBeWrittenKeepTheScoreAndItsSummary() = runTest {
        val store = FakeStore(rank = 2)
        val sprintTimes = FakeSprintTimes(place = 3)
        val stats = FakeStats(failure = IOException("disk full"))
        val records = StoredGameRecords(store, sprintTimes, stats)

        assertEquals(GameOverSummary.Score(2), records.marathonOver())
        assertEquals(
            GameOverSummary.SprintPlace(3),
            records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED),
        )

        assertEquals(1, store.submitted.size)
        assertEquals(1, sprintTimes.submitted.size)
    }

    @Test
    fun whenNothingCanBeWrittenTheCallStillReturnsAndTheNextOneWorks() = runTest {
        val store = FakeStore(rank = 2, failure = IOException("disk full"))
        val stats = FakeStats(failure = IOException("disk full"))
        val records = StoredGameRecords(store, FakeSprintTimes(), stats)

        assertEquals(GameOverSummary.None, records.marathonOver())

        store.failure = null
        stats.failure = null
        assertEquals(GameOverSummary.Score(2), records.marathonOver())
        assertEquals(2, stats.recorded.size)
    }

    @Test
    fun anotherFailureOfTheStatisticsPropagatesAfterTheScoreIsWritten() = runTest {
        val store = FakeStore()
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats(failure = IllegalStateException("bug")))

        val failure = assertFailsWith<IllegalStateException> { records.marathonOver() }

        assertEquals("bug", failure.message)
        assertEquals(1, store.submitted.size)
    }

    @Test
    fun theNextGameWaitsForTheStatisticsOfTheOneBeforeIt() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = FakeStore()
        val records = StoredGameRecords(store, FakeSprintTimes(), FakeStats(gate = gate))

        val first = async { records.marathonOver(score = 1L) }
        val second = async { records.marathonOver(score = 2L) }
        runCurrent()

        assertEquals(listOf(1L), store.submitted.map { it.score })
        assertTrue(!first.isCompleted && !second.isCompleted)

        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(1L, 2L), store.submitted.map { it.score })
        assertTrue(first.isCompleted && second.isCompleted)
    }

    private fun Game.hardDrop(times: Int) = repeat(times) { tick(1, listOf(Input.HardDrop)) }

    @Test
    fun aContinuedGameIsCountedWhole() = runTest {
        val beforeSave = Game(marathon).apply {
            start()
            hardDrop(3)
        }
        assertEquals(3, beforeSave.snapshot().stats.pieces)
        val continued = Game.restore(beforeSave.save())
        continued.resume()
        var drops = 0
        while (continued.status != GameStatus.GAME_OVER && drops++ < 200) continued.hardDrop(1)
        val final = continued.snapshot()
        val stats = StatsRepository(
            PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(tempFolder.root, "continued.preferences_pb") },
            ),
        )

        StoredGameRecords(FakeStore(), FakeSprintTimes(), stats)
            .onGameOver(marathon, final, checkNotNull(final.gameOverReason))

        val uninterrupted = Game(marathon).apply {
            start()
            var count = 0
            while (status != GameStatus.GAME_OVER && count++ < 200) hardDrop(1)
        }.snapshot()
        val recorded = stats.stats.first()
        assertEquals(1, recorded.gamesPlayed)
        assertEquals(uninterrupted.stats.pieces, recorded.totalPieces)
        assertEquals(uninterrupted.score, recorded.totalScore)
        assertEquals(final.elapsedMs, recorded.totalPlayMs)
    }
}
