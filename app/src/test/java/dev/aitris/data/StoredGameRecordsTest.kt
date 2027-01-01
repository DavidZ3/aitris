package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStats
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.SavedGame
import java.io.File
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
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
    private class FakeTimes<T : TimedResult>(
        var place: Int? = 1,
        var failure: Throwable? = null,
    ) : BestTimeStore<T> {
        val submitted = mutableListOf<T>()
        override val times = MutableStateFlow(emptyList<T>())

        override suspend fun submit(result: T): Int? {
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

    private val cheese = GameConfig(seed = 1L, mode = GameMode.CHEESE)

    private fun newRecords(
        highScores: HighScoreStore,
        savedGames: SavedGameStore,
        sprintTimes: BestTimeStore<SprintResult>,
        stats: StatsStore,
        cheeseTimes: BestTimeStore<CheeseResult> = FakeTimes(),
        now: () -> Long = System::currentTimeMillis,
    ) = StoredGameRecords(highScores, savedGames, sprintTimes, cheeseTimes, stats, now)

    private fun final(score: Long = 1234L) =
        Game(marathon).snapshot().copy(score = score, level = 4, lines = 31)

    private suspend fun GameRecords.marathonOver(score: Long = 1234L) =
        onGameOver(marathon, final(score), GameOverReason.BLOCK_OUT)

    @Test
    fun aMarathonGameSubmitsItsResultAtTheTimeOfNowAndReturnsTheRank() = runTest {
        val store = FakeStore(rank = 4)
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats(), now = { 987_654L })

        val summary = records.marathonOver()

        assertEquals(listOf(HighScore(score = 1234L, level = 4, lines = 31, epochMillis = 987_654L)), store.submitted)
        assertEquals(GameOverSummary.Score(4), summary)
    }

    @Test
    fun aMarathonGameOutsideTheTableHasAScoreWithoutARank() = runTest {
        val records = newRecords(FakeStore(rank = null), FakeSavedGames(), FakeTimes(), FakeStats())

        assertEquals(GameOverSummary.Score(null), records.marathonOver())
    }

    @Test
    fun aMarathonGameThatLocksOutSubmitsItsResultToo() = runTest {
        val store = FakeStore(rank = 3)
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats(), now = { 987_654L })

        val summary = records.onGameOver(marathon, final(), GameOverReason.LOCK_OUT)

        assertEquals(listOf(HighScore(score = 1234L, level = 4, lines = 31, epochMillis = 987_654L)), store.submitted)
        assertEquals(GameOverSummary.Score(3), summary)
    }

    @Test
    fun eachRecordIsStampedWithTheTimeAtWhichItIsMade() = runTest {
        val store = FakeStore()
        var time = 1L
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats(), now = { time })

        time = 100L
        records.marathonOver()
        time = 200L
        records.marathonOver()

        assertEquals(listOf(100L, 200L), store.submitted.map { it.epochMillis })
    }

    @Test
    fun byDefaultARecordIsStampedWithTheSystemClock() = runTest {
        val store = FakeStore()
        val records = StoredGameRecords(store, FakeSavedGames(), FakeTimes(), FakeTimes(), FakeStats())
        val before = System.currentTimeMillis()

        records.marathonOver()

        assertTrue(store.submitted.single().epochMillis in before..System.currentTimeMillis())
    }

    private fun finalSprint() = Game(sprint).snapshot().copy(elapsedMs = 61_230L, lines = 40)

    @Test
    fun aSprintThatReachesItsGoalSubmitsItsTimeAndReturnsThePlace() = runTest {
        val store = FakeStore()
        val sprintTimes = FakeTimes<SprintResult>(place = 3)
        val records = newRecords(store, FakeSavedGames(), sprintTimes, FakeStats(), now = { 987_654L })

        val summary = records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

        assertEquals(GameOverSummary.TimePlace(3), summary)
        assertEquals(listOf(SprintResult(61_230L, 987_654L)), sprintTimes.submitted)
        assertEquals(emptyList(), store.submitted)
    }

    @Test
    fun aSprintTimeOutsideTheTableHasNoPlace() = runTest {
        val records = newRecords(FakeStore(), FakeSavedGames(), FakeTimes(place = null), FakeStats())

        val summary = records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

        assertEquals(GameOverSummary.TimePlace(null), summary)
    }

    @Test
    fun aSprintThatTopsOutSubmitsNothing() = runTest {
        for (reason in listOf(GameOverReason.BLOCK_OUT, GameOverReason.LOCK_OUT)) {
            val store = FakeStore()
            val sprintTimes = FakeTimes<SprintResult>()

            val summary = newRecords(store, FakeSavedGames(), sprintTimes, FakeStats()).onGameOver(sprint, finalSprint(), reason)

            assertEquals(GameOverSummary.None, summary)
            assertEquals(emptyList(), store.submitted)
            assertEquals(emptyList(), sprintTimes.submitted)
        }
    }

    private fun finalCheese() =
        Game(cheese).snapshot().copy(elapsedMs = 301_500L, lines = 131, stats = GameStats(pieces = 474))

    @Test
    fun aCheeseGameThatReachesItsGoalSubmitsItsTimeAndPiecesAndReturnsThePlace() = runTest {
        for (place in listOf(3, null)) {
            val store = FakeStore()
            val sprintTimes = FakeTimes<SprintResult>()
            val cheeseTimes = FakeTimes<CheeseResult>(place)
            val records = newRecords(store, FakeSavedGames(), sprintTimes, FakeStats(), cheeseTimes, now = { 987_654L })

            val summary = records.onGameOver(cheese, finalCheese(), GameOverReason.GOAL_REACHED)

            assertEquals(GameOverSummary.TimePlace(place), summary)
            assertEquals(listOf(CheeseResult(301_500L, pieces = 474, epochMillis = 987_654L)), cheeseTimes.submitted)
            assertEquals(emptyList(), sprintTimes.submitted)
            assertEquals(emptyList(), store.submitted)
        }
    }

    @Test
    fun aCheeseGameThatTopsOutSubmitsNothing() = runTest {
        for (reason in listOf(GameOverReason.BLOCK_OUT, GameOverReason.LOCK_OUT)) {
            val store = FakeStore()
            val cheeseTimes = FakeTimes<CheeseResult>()
            val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats(), cheeseTimes)

            assertEquals(GameOverSummary.None, records.onGameOver(cheese, finalCheese(), reason))

            assertEquals(emptyList(), store.submitted)
            assertEquals(emptyList(), cheeseTimes.submitted)
        }
    }

    @Test
    fun noOtherGameTouchesTheCheeseTimes() = runTest {
        for (config in listOf(marathon, sprint, GameConfig(seed = 1L, mode = GameMode.ZEN))) {
            for (reason in GameOverReason.entries) {
                val cheeseTimes = FakeTimes<CheeseResult>()
                val records = newRecords(FakeStore(), FakeSavedGames(), FakeTimes(), FakeStats(), cheeseTimes)

                records.onGameOver(config, final(), reason)

                assertEquals(emptyList(), cheeseTimes.submitted, "${config.mode} $reason")
            }
        }
    }

    @Test
    fun aCheeseTimeThatCannotBeWrittenStillCountsTheGameAndRemovesTheSave() = runTest {
        val savedGames = FakeSavedGames()
        val stats = FakeStats()
        val cheeseTimes = FakeTimes<CheeseResult>(failure = IOException("disk full"))
        val records = newRecords(FakeStore(), savedGames, FakeTimes(), stats, cheeseTimes)
        records.onPaused(saved(mode = GameMode.CHEESE))

        assertEquals(GameOverSummary.None, records.onGameOver(cheese, finalCheese(), GameOverReason.GOAL_REACHED))

        assertEquals(1, stats.recorded.size)
        assertNull(savedGames.stored)
    }

    @Test
    fun aMarathonGameDoesNotTouchTheSprintTimes() = runTest {
        for (reason in GameOverReason.entries) {
            val sprintTimes = FakeTimes<SprintResult>()

            newRecords(FakeStore(), FakeSavedGames(), sprintTimes, FakeStats()).onGameOver(marathon, final(), reason)

            assertEquals(emptyList(), sprintTimes.submitted)
        }
    }

    @Test
    fun aFailedSprintWriteGivesNoSummaryAndTheNextCallStillWorks() = runTest {
        val sprintTimes = FakeTimes<SprintResult>(place = 2, failure = IOException("disk full"))
        val records = newRecords(FakeStore(), FakeSavedGames(), sprintTimes, FakeStats())

        assertEquals(GameOverSummary.None, records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED))

        sprintTimes.failure = null
        assertEquals(
            GameOverSummary.TimePlace(2),
            records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED),
        )
    }

    @Test
    fun aZenGameSubmitsNothing() = runTest {
        val store = FakeStore()
        val zen = GameConfig(seed = 1L, mode = GameMode.ZEN)

        val sprintTimes = FakeTimes<SprintResult>()

        val summary = newRecords(store, FakeSavedGames(), sprintTimes, FakeStats()).onGameOver(zen, final(), GameOverReason.BLOCK_OUT)

        assertEquals(GameOverSummary.None, summary)
        assertEquals(emptyList(), store.submitted)
        assertEquals(emptyList(), sprintTimes.submitted)
    }

    @Test
    fun callsWaitForTheWriteBeforeThemAndTakeEffectInOrder() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = FakeStore(gate = gate)
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats())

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
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats())

        assertEquals(GameOverSummary.None, records.marathonOver())

        store.failure = null
        assertEquals(GameOverSummary.Score(2), records.marathonOver())
    }

    @Test
    fun otherFailuresPropagateAndTheNextCallStillWorks() = runTest {
        val store = FakeStore(rank = 2, failure = IllegalStateException("bug"))
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats())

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
        assertEquals(listOf(SprintResult(61_230L, 555L)), sprintTimesRepository(dataStore).times.first())

        graph.records.onGameOver(cheese, finalCheese(), GameOverReason.GOAL_REACHED)

        assertEquals(listOf(CheeseResult(301_500L, 474, 555L)), graph.cheeseTimes.times.first())
        assertEquals(listOf(CheeseResult(301_500L, 474, 555L)), cheeseTimesRepository(dataStore).times.first())
        assertEquals(1, graph.sprintTimes.times.first().size)

        assertEquals(3, graph.stats.stats.first().gamesPlayed)
        assertEquals(3, StatsRepository(dataStore).stats.first().gamesPlayed)
    }

    @Test
    fun everyFinishedGameOfEveryModeIsCountedOnce() = runTest {
        for (mode in GameMode.entries) {
            for (reason in GameOverReason.entries) {
                val stats = FakeStats()
                val config = GameConfig(seed = 1L, mode = mode)
                val final = final()

                newRecords(FakeStore(), FakeSavedGames(), FakeTimes(), stats).onGameOver(config, final, reason)

                assertEquals(listOf(mode to final), stats.recorded, "$mode $reason")
            }
        }
    }

    @Test
    fun aScoreThatCannotBeWrittenStillCountsTheGame() = runTest {
        val stats = FakeStats()
        val records = newRecords(FakeStore(failure = IOException("disk full")), FakeSavedGames(), FakeTimes(), stats)

        assertEquals(GameOverSummary.None, records.marathonOver())

        assertEquals(1, stats.recorded.size)
    }

    @Test
    fun aSprintTimeThatCannotBeWrittenStillCountsTheGame() = runTest {
        val stats = FakeStats()
        val sprintTimes = FakeTimes<SprintResult>(failure = IOException("disk full"))
        val records = newRecords(FakeStore(), FakeSavedGames(), sprintTimes, stats)

        records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

        assertEquals(1, stats.recorded.size)
    }

    @Test
    fun aScoreWriteThatFailsAfterSuspendingStillCountsTheGame() = runTest {
        val gate = CompletableDeferred<Unit>()
        val stats = FakeStats()
        val store = FakeStore(gate = gate, failure = IOException("disk full"))
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), stats)

        val summary = async { records.marathonOver() }
        runCurrent()
        gate.complete(Unit)

        assertEquals(GameOverSummary.None, summary.await())
        assertEquals(1, stats.recorded.size)
    }

    @Test
    fun statisticsThatCannotBeWrittenKeepTheScoreAndItsSummary() = runTest {
        val store = FakeStore(rank = 2)
        val sprintTimes = FakeTimes<SprintResult>(place = 3)
        val stats = FakeStats(failure = IOException("disk full"))
        val records = newRecords(store, FakeSavedGames(), sprintTimes, stats)

        assertEquals(GameOverSummary.Score(2), records.marathonOver())
        assertEquals(
            GameOverSummary.TimePlace(3),
            records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED),
        )

        assertEquals(1, store.submitted.size)
        assertEquals(1, sprintTimes.submitted.size)
    }

    @Test
    fun whenNothingCanBeWrittenTheCallStillReturnsAndTheNextOneWorks() = runTest {
        val store = FakeStore(rank = 2, failure = IOException("disk full"))
        val stats = FakeStats(failure = IOException("disk full"))
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), stats)

        assertEquals(GameOverSummary.None, records.marathonOver())

        store.failure = null
        stats.failure = null
        assertEquals(GameOverSummary.Score(2), records.marathonOver())
        assertEquals(2, stats.recorded.size)
    }

    @Test
    fun anotherFailureOfTheStatisticsPropagatesAfterTheScoreIsWritten() = runTest {
        val store = FakeStore()
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats(failure = IllegalStateException("bug")))

        val failure = assertFailsWith<IllegalStateException> { records.marathonOver() }

        assertEquals("bug", failure.message)
        assertEquals(1, store.submitted.size)
    }

    @Test
    fun theNextGameWaitsForTheStatisticsOfTheOneBeforeIt() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = FakeStore()
        val records = newRecords(store, FakeSavedGames(), FakeTimes(), FakeStats(gate = gate))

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

        newRecords(FakeStore(), FakeSavedGames(), FakeTimes(), stats)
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

    /**
     * A saved game store in memory. It notes each write in [log], then waits for [gate] and throws
     * [failure] if they are set; only then has the write taken effect.
     */
    private class FakeSavedGames(
        var gate: CompletableDeferred<Unit>? = null,
        var failure: Throwable? = null,
        val log: MutableList<String> = mutableListOf(),
    ) : SavedGameStore {
        var stored: SavedGame? = null
        override val hasSavedGame: Flow<Boolean> get() = MutableStateFlow(stored != null)

        override suspend fun save(game: SavedGame) {
            write("save")
            stored = game
        }

        override suspend fun load(): SavedGame? = stored

        override suspend fun clear() {
            write("clear")
            stored = null
        }

        private suspend fun write(name: String) {
            log += name
            gate?.await()
            failure?.let { throw it }
        }
    }

    /** A running game after [drops] hard drops, as a pause saves it. */
    private fun saved(drops: Int = 1, mode: GameMode = GameMode.MARATHON): SavedGame {
        val game = Game(GameConfig(seed = 1L, mode = mode))
        game.start()
        repeat(drops) { game.tick(16, listOf(Input.HardDrop)) }
        return game.save()
    }

    /** Runs nothing until [runQueued] is called, like a UI dispatcher between two frames. */
    private class QueuedDispatcher : CoroutineDispatcher() {
        private val queued = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queued.addLast(block)
        }

        fun runQueued() {
            while (queued.isNotEmpty()) queued.removeFirst().run()
        }
    }

    /** A DataStore whose writes wait for [gate] while it is set. */
    private class GatedDataStore(private val real: DataStore<Preferences>) : DataStore<Preferences> {
        var gate: CompletableDeferred<Unit>? = null
        override val data: Flow<Preferences> get() = real.data

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            gate?.await()
            return real.updateData(transform)
        }
    }

    private fun TestScope.newDataStore(name: String): DataStore<Preferences> {
        val file = File(tempFolder.root, "$name.preferences_pb")
        return PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
    }

    @Test
    fun aPausedGameIsSavedAndLoadsBackEqual() = runTest {
        val repository = SavedGameRepository(newDataStore("saved"))
        val records = newRecords(FakeStore(), repository, FakeTimes(), FakeStats())
        val game = saved(drops = 3)

        records.onPaused(game)

        assertEquals(game, repository.load())
    }

    @Test
    fun aGameOverRecordsTheScoreAndOnlyThenRemovesTheSave() = runTest {
        val log = mutableListOf<String>()
        val savedGames = FakeSavedGames(log = log)
        val gate = CompletableDeferred<Unit>()
        val store = FakeStore(gate = gate)
        val records = newRecords(store, savedGames, FakeTimes(), FakeStats())
        records.onPaused(saved())
        log.clear()

        val over = async { records.marathonOver() }
        runCurrent()

        // While the score is being written the save is still there: a killed process loses neither.
        assertEquals(1, store.submitted.size)
        assertEquals(emptyList(), log)

        gate.complete(Unit)

        assertEquals(GameOverSummary.Score(1), over.await())
        assertEquals(listOf("clear"), log)
        assertNull(savedGames.stored)
    }


    @Test
    fun theSaveOfAFinishedGameIsKeptUntilItsStatisticsAreWritten() = runTest {
        val savedGames = FakeSavedGames()
        val gate = CompletableDeferred<Unit>()
        val stats = FakeStats(gate = gate)
        val records = recordsWith(savedGames, stats)
        records.onPaused(saved())

        val over = async { records.marathonOver() }
        runCurrent()

        // A process killed now still has the save, so the game can be finished and counted.
        assertEquals(1, stats.recorded.size)
        assertEquals(listOf("save"), savedGames.log)

        gate.complete(Unit)
        over.await()
        assertEquals(listOf("save", "clear"), savedGames.log)
    }
    @Test
    fun aReachedSprintGoalRemovesTheSaveAlsoWhenItsTimeCannotBeWritten() = runTest {
        for (failure in listOf(null, IOException("disk full"))) {
            val savedGames = FakeSavedGames()
            val records = newRecords(FakeStore(), savedGames, FakeTimes(failure = failure), FakeStats())
            records.onPaused(saved())

            records.onGameOver(sprint, finalSprint(), GameOverReason.GOAL_REACHED)

            assertNull(savedGames.stored, "save left, failure $failure")
        }
    }

    @Test
    fun aGameOverRemovesTheSaveInEveryMode() = runTest {
        for (mode in GameMode.entries) {
            val savedGames = FakeSavedGames()
            val records = newRecords(FakeStore(), savedGames, FakeTimes(), FakeStats())
            records.onPaused(saved())

            records.onGameOver(GameConfig(seed = 1L, mode = mode), final(), GameOverReason.BLOCK_OUT)

            assertNull(savedGames.stored, "save left after a $mode game")
        }
    }

    @Test
    fun aGameOverRemovesTheSaveEvenWhenTheScoreCannotBeWritten() = runTest {
        val savedGames = FakeSavedGames()
        val records = newRecords(FakeStore(failure = IOException("disk full")), savedGames, FakeTimes(), FakeStats())
        records.onPaused(saved())

        assertEquals(GameOverSummary.None, records.marathonOver())

        assertNull(savedGames.stored)
    }

    @Test
    fun aSaveThatCannotBeRemovedDoesNotLoseTheScore() = runTest {
        val savedGames = FakeSavedGames(failure = IOException("disk full"))
        val store = FakeStore(rank = 3)
        val records = newRecords(store, savedGames, FakeTimes(), FakeStats())

        assertEquals(GameOverSummary.Score(3), records.marathonOver())

        assertEquals(1, store.submitted.size)
        assertEquals(listOf("clear"), savedGames.log)
    }

    @Test
    fun abandoningRemovesTheSaveAndSubmitsNoScore() = runTest {
        val store = FakeStore()
        val savedGames = FakeSavedGames()
        val records = newRecords(store, savedGames, FakeTimes(), FakeStats())
        records.onPaused(saved())

        records.onAbandoned()

        assertNull(savedGames.stored)
        assertEquals(emptyList(), store.submitted)
    }

    @Test
    fun theSaveOfTheNextGameSurvivesAGameOverThatIsStillBeingWritten() = runTest {
        val gate = CompletableDeferred<Unit>()
        val savedGames = FakeSavedGames()
        val records = newRecords(FakeStore(gate = gate), savedGames, FakeTimes(), FakeStats())
        val next = saved(drops = 2)

        launch { records.marathonOver() }
        launch { records.onPaused(next) }
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertEquals(next, savedGames.stored)
    }

    @Test
    fun aPauseStillBeingWrittenDoesNotBringBackAFinishedGame() = runTest {
        val gate = CompletableDeferred<Unit>()
        val savedGames = FakeSavedGames(gate = gate)
        val records = newRecords(FakeStore(), savedGames, FakeTimes(), FakeStats())

        launch { records.onPaused(saved()) }
        launch { records.marathonOver() }
        runCurrent()
        assertEquals(listOf("save"), savedGames.log)
        savedGames.gate = null
        gate.complete(Unit)
        runCurrent()

        assertNull(savedGames.stored)
    }

    @Test
    fun aPauseStillBeingWrittenDoesNotBringBackAnAbandonedGame() = runTest {
        val gate = CompletableDeferred<Unit>()
        val savedGames = FakeSavedGames(gate = gate)
        val records = newRecords(FakeStore(), savedGames, FakeTimes(), FakeStats())

        launch { records.onPaused(saved()) }
        launch { records.onAbandoned() }
        runCurrent()
        assertEquals(listOf("save"), savedGames.log)
        savedGames.gate = null
        gate.complete(Unit)
        runCurrent()

        assertNull(savedGames.stored)
    }

    @Test
    fun aSaveOrARemovalThatFailsWithAnIoExceptionDoesNotThrowAndTheNextCallWorks() = runTest {
        val savedGames = FakeSavedGames(failure = IOException("disk full"))
        val records = newRecords(FakeStore(), savedGames, FakeTimes(), FakeStats())

        records.onPaused(saved())
        records.onAbandoned()
        savedGames.failure = null
        records.onPaused(saved())

        assertEquals(saved(), savedGames.stored)
    }

    @Test
    fun otherFailuresOfASavePropagate() = runTest {
        val records = newRecords(FakeStore(), FakeSavedGames(failure = IllegalStateException("bug")), FakeTimes(), FakeStats())

        assertEquals("bug", assertFailsWith<IllegalStateException> { records.onPaused(saved()) }.message)
        assertEquals("bug", assertFailsWith<IllegalStateException> { records.onAbandoned() }.message)
    }

    @Test
    fun theGraphLoadsTheGameItsRecordsSaved() = runTest {
        val graph = AppGraph(newDataStore("graph-save"))
        assertFalse(graph.hasSavedGame.first())
        assertNull(graph.loadSavedGame())
        val game = saved(drops = 2)

        graph.records.onPaused(game)

        assertTrue(graph.hasSavedGame.first())
        assertEquals(game, graph.loadSavedGame())
    }

    @Test
    fun theGraphDoesNotAnswerForASaveThatIsStillBeingRemoved() = runTest {
        val dataStore = GatedDataStore(newDataStore("graph-gated"))
        val graph = AppGraph(dataStore)
        graph.records.onPaused(saved())
        val gate = CompletableDeferred<Unit>()
        dataStore.gate = gate

        // The game is over and "Menu" is tapped at once: the stored game is still in the file.
        launch { graph.records.marathonOver() }
        val offered = async { graph.hasSavedGame.first() }
        val loaded = async { graph.loadSavedGame() }
        runCurrent()
        assertFalse(offered.isCompleted)
        assertFalse(loaded.isCompleted)

        dataStore.gate = null
        gate.complete(Unit)

        assertFalse(offered.await())
        assertNull(loaded.await())
    }

    @Test
    fun aCollectorThatHasNotHadItsTurnDoesNotHoldUpTheRecords() = runTest {
        val dataStore = GatedDataStore(newDataStore("graph-collector"))
        val graph = AppGraph(dataStore)
        val gate = CompletableDeferred<Unit>()
        dataStore.gate = gate
        launch { graph.records.onPaused(saved()) }
        runCurrent()
        // The menu, on a dispatcher that gets no turn: it waits for the write that is running.
        val menu = QueuedDispatcher()
        val collector = launch(menu) { graph.hasSavedGame.first() }
        menu.runQueued()

        dataStore.gate = null
        gate.complete(Unit)
        val later = async { graph.records.onAbandoned() }
        runCurrent()
        val completed = later.isCompleted
        // Gives the collector its turns before the assertion: a lock it held would hang the test.
        collector.cancel()
        menu.runQueued()

        assertTrue(completed)
    }

    @Test
    fun theGraphLoadsTheSaveThatIsStillBeingWritten() = runTest {
        val dataStore = GatedDataStore(newDataStore("graph-pending"))
        val graph = AppGraph(dataStore)
        graph.records.onPaused(saved(drops = 1))
        val gate = CompletableDeferred<Unit>()
        dataStore.gate = gate
        val newer = saved(drops = 2)

        launch { graph.records.onPaused(newer) }
        val loaded = async { graph.loadSavedGame() }
        runCurrent()
        dataStore.gate = null
        gate.complete(Unit)

        assertEquals(newer, loaded.await())
    }

    private fun recordsWith(savedGames: SavedGameStore, stats: StatsStore) =
        newRecords(FakeStore(), savedGames, FakeTimes(), stats)

    @Test
    fun anAbandonedZenGameIsCountedOnceFromItsSaveAndTheSaveIsGone() = runTest {
        val savedGames = FakeSavedGames()
        val stats = FakeStats()
        val records = recordsWith(savedGames, stats)
        val game = saved(drops = 3, mode = GameMode.ZEN)
        records.onPaused(game)

        records.onAbandoned()
        records.onAbandoned()

        assertEquals(listOf(GameMode.ZEN to Game.restore(game).snapshot()), stats.recorded)
        assertEquals(3, stats.recorded.single().second.stats.pieces)
        assertNull(savedGames.stored)
    }

    @Test
    fun anAbandonedZenGameInWhichNoPieceWasPlacedIsNotCounted() = runTest {
        // Played, held and dropped a little, but nothing has locked.
        val game = Game(GameConfig(seed = 1L, mode = GameMode.ZEN)).apply {
            start()
            tick(16, listOf(Input.Hold, Input.MoveLeftPressed, Input.SoftDropPressed))
            tick(100)
        }
        assertEquals(0, game.snapshot().stats.pieces)
        assertTrue(game.snapshot().elapsedMs > 0)
        val savedGames = FakeSavedGames()
        val stats = FakeStats()
        val records = recordsWith(savedGames, stats)
        records.onPaused(game.save())

        records.onAbandoned()

        assertEquals(emptyList(), stats.recorded)
        assertNull(savedGames.stored)
    }

    @Test
    fun anAbandonedGameThatIsNotZenIsNotCounted() = runTest {
        for (mode in GameMode.entries.filter { it != GameMode.ZEN }) {
            val savedGames = FakeSavedGames()
            val stats = FakeStats()
            val records = recordsWith(savedGames, stats)
            records.onPaused(saved(mode = mode))

            records.onAbandoned()

            assertEquals(emptyList(), stats.recorded, "$mode")
            assertNull(savedGames.stored, "save left, $mode")
        }
    }

    @Test
    fun abandoningWithNothingStoredCountsNothing() = runTest {
        val stats = FakeStats()

        recordsWith(FakeSavedGames(), stats).onAbandoned()

        assertEquals(emptyList(), stats.recorded)
    }

    @Test
    fun theZenSaveIsRemovedAlsoWhenTheGameCannotBeCounted() = runTest {
        val savedGames = FakeSavedGames()
        val records = recordsWith(savedGames, FakeStats(failure = IOException("disk full")))
        records.onPaused(saved(mode = GameMode.ZEN))

        records.onAbandoned()

        assertNull(savedGames.stored)
    }

    @Test
    fun theZenSaveIsKeptUntilTheStatisticsAreWritten() = runTest {
        val savedGames = FakeSavedGames()
        val gate = CompletableDeferred<Unit>()
        val records = recordsWith(savedGames, FakeStats(gate = gate))
        records.onPaused(saved(mode = GameMode.ZEN))

        val abandoned = async { records.onAbandoned() }
        runCurrent()
        assertEquals(listOf("save"), savedGames.log)

        gate.complete(Unit)
        abandoned.await()
        assertEquals(listOf("save", "clear"), savedGames.log)
    }

    @Test
    fun aZenGameAbandonedWhileItsPauseIsStillBeingWrittenIsCounted() = runTest {
        val gate = CompletableDeferred<Unit>()
        val savedGames = FakeSavedGames(gate = gate)
        val stats = FakeStats()
        val records = recordsWith(savedGames, stats)

        launch { records.onPaused(saved(mode = GameMode.ZEN)) }
        launch { records.onAbandoned() }
        runCurrent()
        savedGames.gate = null
        gate.complete(Unit)
        runCurrent()

        assertEquals(1, stats.recorded.size)
        assertNull(savedGames.stored)
    }

    @Test
    fun theGraphCountsItsAbandonedZenGame() = runTest {
        val graph = AppGraph(newDataStore("graph-zen"))
        graph.records.onPaused(saved(drops = 2, mode = GameMode.ZEN))

        graph.records.onAbandoned()

        val stats = graph.stats.stats.first()
        assertEquals(1, stats.gamesPlayed)
        assertEquals(2, stats.totalPieces)
        assertEquals(0L, stats.bestScore)
        assertNull(graph.loadSavedGame())
    }
}
