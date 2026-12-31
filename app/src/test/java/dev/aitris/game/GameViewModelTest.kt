package dev.stackfall.game

import androidx.compose.runtime.BroadcastFrameClock
import androidx.lifecycle.viewModelScope
import dev.stackfall.MainDispatcherRule
import dev.stackfall.data.DailyResult
import dev.stackfall.data.DailyScore
import dev.stackfall.data.DailyScoreStore
import dev.stackfall.data.GameOverSummary
import dev.stackfall.data.GameRecords
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreStore
import dev.stackfall.data.LifetimeStats
import dev.stackfall.data.SavedGameStore
import dev.stackfall.data.SprintResult
import dev.stackfall.data.SprintTimeStore
import dev.stackfall.data.StatsStore
import dev.stackfall.data.StoredGameRecords
import dev.stackfall.engine.ActivePiece
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.engine.PieceType
import dev.stackfall.engine.Rotation
import dev.stackfall.engine.SavedGame
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Rule

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    /** What a [FakeRecords] was told about one finished game. */
    private data class Record(val config: GameConfig, val final: GameSnapshot, val reason: GameOverReason)

    /** One call to a [FakeRecords], in the order they came. */
    private sealed interface Call {
        data object Over : Call
        data class Paused(val saved: SavedGame) : Call
        data object Abandoned : Call
    }

    /**
     * Notes each call. With a [gate], a game over suspends until the gate completes, and only then
     * counts as [completed], as a real write would. [writeGate] does the same for [written] writes.
     */
    private class FakeRecords(
        private val summary: GameOverSummary = GameOverSummary.Score(1),
        var gate: CompletableDeferred<Unit>? = null,
        private val failure: Throwable? = null,
        private val writeGate: CompletableDeferred<Unit>? = null,
        private val onAbandon: () -> Unit = {},
    ) : GameRecords {
        val calls = mutableListOf<Record>()
        val log = mutableListOf<Call>()
        var completed = 0
        var written = 0

        override suspend fun onGameOver(
            config: GameConfig,
            final: GameSnapshot,
            reason: GameOverReason,
        ): GameOverSummary {
            calls += Record(config, final, reason)
            log += Call.Over
            gate?.await()
            failure?.let { throw it }
            completed++
            return summary
        }

        override suspend fun onPaused(saved: SavedGame) = write(Call.Paused(saved))

        override suspend fun onAbandoned() {
            onAbandon()
            write(Call.Abandoned)
        }

        private suspend fun write(call: Call) {
            log += call
            writeGate?.await()
            written++
        }
    }

    private fun emptySavedGames() = object : SavedGameStore {
        override val hasSavedGame: Flow<Boolean> = flowOf(false)

        override suspend fun save(game: SavedGame) = Unit

        override suspend fun load(): SavedGame? = null

        override suspend fun clear() = Unit
    }

    /** Notes the mode of each game it is told about in [recorded]. */
    private fun recordingStats(recorded: MutableList<GameMode>) = object : StatsStore {
        override val stats = MutableStateFlow(LifetimeStats())

        override suspend fun record(mode: GameMode, final: GameSnapshot) {
            recorded += mode
        }
    }

    private fun noDailyScores() = object : DailyScoreStore {
        override val scores = MutableStateFlow(emptyList<DailyScore>())

        override suspend fun submit(score: DailyScore) = DailyResult(best = score.score, isNewBest = true)
    }

    private fun newViewModel(records: GameRecords) =
        GameViewModel(configFactory = { GameConfig(seed = 42) }, records = records)

    /** Starts a game and plays it to game over. Returns the time of the last frame sent. */
    private fun GameViewModel.playToGameOver(): Long {
        start()
        advanceFrame(0)
        val nanos = dropUntilGameOver(0L)
        assertEquals(GameStatus.GAME_OVER, state.value.status)
        return nanos
    }

    private fun newViewModel() = GameViewModel(configFactory = { GameConfig(seed = 42) })

    /** Collects [GameViewModel.events] into the returned list. Must be called before the events are emitted. */
    private fun TestScope.collectEvents(vm: GameViewModel): MutableList<GameEvent> {
        val received = mutableListOf<GameEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.events.collect { received.add(it) }
        }
        return received
    }

    @Test
    fun stateIsReadyBeforeStart() {
        val vm = newViewModel()
        assertEquals(GameStatus.READY, vm.state.value.status)
    }

    @Test
    fun startSpawnsFirstPieceAtSpawnPosition() {
        val vm = newViewModel()
        vm.start()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
        assertEquals(ActivePiece(PieceType.I, Rotation.SPAWN, 3, 17), vm.state.value.active)
    }

    @Test
    fun tenHundredMillisecondFramesFallOneRowPerSecond() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        for (k in 1..10) vm.advanceFrame(k * 100_000_000L)
        assertEquals(16, vm.state.value.active?.y)
        assertEquals(1000L, vm.state.value.elapsedMs)
    }

    @Test
    fun longFrameIsClampedToOneHundredMilliseconds() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(5_000_000_000L)
        assertEquals(100L, vm.state.value.elapsedMs)
    }

    @Test
    fun clampedFrameDropsTheRemainderInsteadOfCarryingIt() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(5_000_900_000L)
        assertEquals(100L, vm.state.value.elapsedMs)
        vm.advanceFrame(5_017_000_000L)
        assertEquals(116L, vm.state.value.elapsedMs)
    }

    @Test
    fun subMillisecondRemainderCarriesOverToNextFrame() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(16_500_000L)
        assertEquals(16L, vm.state.value.elapsedMs)
        vm.advanceFrame(33_000_000L)
        assertEquals(33L, vm.state.value.elapsedMs)
    }

    @Test
    fun inputIsAppliedOnTheNextFrame() {
        val vm = newViewModel()
        vm.start()
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        assertEquals(38L, vm.state.value.score)
        assertEquals(PieceType.O, vm.state.value.active?.type)
    }

    @Test
    fun inputIsAppliedOnlyOnceAcrossFrames() {
        val vm = newViewModel()
        vm.start()
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        vm.advanceFrame(32_000_000L)
        assertEquals(38L, vm.state.value.score)
    }

    @Test
    fun inputsAreAppliedInTheOrderTheyWereQueued() {
        val vm = newViewModel()
        vm.start()
        vm.onInput(Input.MoveLeftPressed)
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        assertEquals(PieceType.I, vm.state.value.board[2, 0])
        assertEquals(null, vm.state.value.board[6, 0])
    }

    @Test
    fun pauseStopsTimeUntilResume() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(100_000_000L)
        assertEquals(100L, vm.state.value.elapsedMs)

        vm.pause()
        assertEquals(GameStatus.PAUSED, vm.state.value.status)
        vm.advanceFrame(200_000_000L)
        assertEquals(100L, vm.state.value.elapsedMs)

        vm.resume()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
    }

    @Test
    fun restartAfterHardDropResetsScoreAndPlays() {
        val vm = newViewModel()
        vm.start()
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        assertEquals(38L, vm.state.value.score)

        vm.restart()
        assertEquals(0L, vm.state.value.score)
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
    }

    @Test
    fun restartDropsInputsQueuedForThePreviousGame() {
        val vm = newViewModel()
        vm.start()
        vm.onInput(Input.HardDrop)
        vm.restart()
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        assertEquals(0L, vm.state.value.score)
        assertEquals(PieceType.I, vm.state.value.active?.type)
    }

    @Test
    fun restartKeepsTheFrameClockRunning() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(100_500_000L)
        vm.restart()
        vm.advanceFrame(200_000_000L)
        assertEquals(100L, vm.state.value.elapsedMs)
    }

    @Test
    fun secondStartIsANoOp() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(100_000_000L)
        val before = vm.state.value
        vm.start()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
        assertEquals(before, vm.state.value)
    }

    @Test
    fun startEmitsTheSpawnEventAndRestartEmitsItAgain() = runTest {
        val vm = newViewModel()
        val received = collectEvents(vm)
        vm.start()
        assertEquals(listOf<GameEvent>(GameEvent.Spawned(PieceType.I)), received)
        vm.restart()
        assertEquals(listOf<GameEvent>(GameEvent.Spawned(PieceType.I), GameEvent.Spawned(PieceType.I)), received)
    }

    @Test
    fun hardDropFrameEmitsDropLockAndSpawnInOrder() = runTest {
        val vm = newViewModel()
        val received = collectEvents(vm)
        vm.start()
        received.clear()
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        assertEquals(GameEvent.HardDropped(19), received[0])
        assertEquals(
            listOf(GameEvent.HardDropped::class, GameEvent.PieceLocked::class, GameEvent.Spawned::class),
            received.map { it::class },
        )
        assertEquals(GameEvent.Spawned(PieceType.O), received.last())
    }

    @Test
    fun runFrameLoopStartsWithAFreshClockEachLaunch() = runTest {
        val vm = newViewModel()
        vm.start()
        val clock = BroadcastFrameClock()

        var loop = launch(clock) { vm.runFrameLoop() }
        runCurrent()
        clock.sendFrame(0L)
        runCurrent()
        clock.sendFrame(100_000_000L)
        runCurrent()
        assertEquals(100L, vm.state.value.elapsedMs)
        loop.cancel()
        runCurrent()

        loop = launch(clock) { vm.runFrameLoop() }
        runCurrent()
        clock.sendFrame(5_000_000_000L)
        runCurrent()
        assertEquals(100L, vm.state.value.elapsedMs)
        loop.cancel()
    }

    /** Hard-drops one piece per frame until the game is over. Returns the time of the last frame sent. */
    private fun GameViewModel.dropUntilGameOver(startNanos: Long): Long {
        var nanos = startNanos
        // A block-out comes after roughly 20 pieces stacked in the spawn columns; 200 is a safety bound.
        repeat(200) {
            if (state.value.status == GameStatus.GAME_OVER) return nanos
            onInput(Input.HardDrop)
            nanos += 16_000_000L
            advanceFrame(nanos)
        }
        return nanos
    }

    @Test
    fun restartUsesAFreshConfigEachTime() {
        val seeds = mutableListOf(42L, 7L)
        var factoryCalls = 0
        val vm = GameViewModel(
            configFactory = {
                factoryCalls += 1
                GameConfig(seed = seeds.removeAt(0))
            },
        )
        vm.start()
        assertEquals(PieceType.I, vm.state.value.active?.type)

        vm.restart()
        assertEquals(PieceType.L, vm.state.value.active?.type)
        assertEquals(2, factoryCalls)
    }

    @Test
    fun resumeAfterPauseAdvancesTimeAgain() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(100_000_000L)
        vm.pause()
        vm.advanceFrame(200_000_000L)
        vm.advanceFrame(300_000_000L)
        assertEquals(100L, vm.state.value.elapsedMs)

        vm.resume()
        vm.advanceFrame(400_000_000L)
        assertEquals(200L, vm.state.value.elapsedMs)
    }

    @Test
    fun inputIsNotAppliedBeforeTheNextFrame() = runTest {
        val vm = newViewModel()
        val received = collectEvents(vm)
        vm.start()
        vm.advanceFrame(0)
        received.clear()
        val before = vm.state.value
        vm.onInput(Input.HardDrop)
        assertEquals(before, vm.state.value)
        assertEquals(emptyList<GameEvent>(), received)

        vm.advanceFrame(16_000_000L)
        assertEquals(38L, vm.state.value.score)
        assertEquals(GameEvent.HardDropped(19), received.first())
    }

    @Test
    fun gameOverThenRestartPlaysAgain() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        val lastNanos = vm.dropUntilGameOver(0L)
        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)

        vm.restart()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
        assertEquals(0L, vm.state.value.score)

        vm.onInput(Input.HardDrop)
        vm.advanceFrame(lastNanos + 16_000_000L)
        assertEquals(38L, vm.state.value.score)
    }

    @Test
    fun pauseAndResumeBeforeStartAreNoOps() {
        val vm = newViewModel()
        vm.pause()
        assertEquals(GameStatus.READY, vm.state.value.status)
        vm.resume()
        assertEquals(GameStatus.READY, vm.state.value.status)

        vm.start()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
    }

    @Test
    fun resumeWhilePlayingIsANoOp() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.resume()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
        vm.advanceFrame(100_000_000L)
        assertEquals(100L, vm.state.value.elapsedMs)
    }

    @Test
    fun pauseAndResumeAfterGameOverAreNoOps() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.dropUntilGameOver(0L)
        val over = vm.state.value
        assertEquals(GameStatus.GAME_OVER, over.status)

        vm.pause()
        assertEquals(over, vm.state.value)
        vm.resume()
        assertEquals(over, vm.state.value)
    }

    @Test
    fun eventsAreNotLostOnTheLongestFrame() = runTest {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        val received = mutableListOf<GameEvent>()
        // A slow collector: it subscribes, then has not taken any event when the frame emits its burst.
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
            vm.events.collect { received.add(it) }
        }
        runCurrent()

        vm.onInput(Input.MoveLeftPressed)
        vm.onInput(Input.MoveLeftReleased)
        vm.onInput(Input.MoveRightPressed)
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(100_000_000L)
        runCurrent()

        assertEquals(
            listOf(
                GameEvent.Moved::class,
                GameEvent.Moved::class,
                GameEvent.HardDropped::class,
                GameEvent.PieceLocked::class,
                GameEvent.Spawned::class,
            ),
            received.map { it::class },
        )
        assertEquals(GameEvent.HardDropped(19), received[2])
        assertEquals(GameEvent.Spawned(PieceType.O), received.last())
    }

    @Test
    fun inputQueuedBeforePauseIsNotReplayedOnResume() = runTest {
        // Queued after the last frame and before pause(), with no frame run while paused (the frame loop is cancelled on auto-pause).
        val vm = newViewModel()
        val received = collectEvents(vm)
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        vm.onInput(Input.HardDrop)
        vm.pause()
        val pausedActive = vm.state.value.active
        received.clear()
        vm.resume()
        vm.advanceFrame(32_000_000L)
        assertEquals(pausedActive, vm.state.value.active)
        assertEquals(emptyList<GameEvent>(), received)
    }

    @Test
    fun inputQueuedWhilePausedIsNotReplayedOnResume() = runTest {
        val vm = newViewModel()
        val received = collectEvents(vm)
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        vm.pause()
        val pausedActive = vm.state.value.active
        vm.onInput(Input.HardDrop)
        received.clear()
        vm.resume()
        vm.advanceFrame(32_000_000L)
        assertEquals(pausedActive, vm.state.value.active)
        assertEquals(emptyList<GameEvent>(), received)
    }

    @Test
    fun resumeWhilePlayingKeepsQueuedInputs() = runTest {
        val vm = newViewModel()
        val received = collectEvents(vm)
        vm.start()
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        vm.onInput(Input.MoveLeftPressed)
        received.clear()
        vm.resume()
        vm.advanceFrame(32_000_000L)
        assertEquals(listOf<GameEvent>(GameEvent.Moved), received)
    }

    @Test
    fun softDropHeldAcrossPauseDoesNotKeepDroppingAfterResume() {
        val vm = newViewModel()
        vm.start()
        vm.advanceFrame(0)
        vm.onInput(Input.SoftDropPressed)
        vm.advanceFrame(16_000_000L)
        vm.pause()
        vm.onInput(Input.SoftDropReleased)
        vm.resume()
        for (k in 1..10) vm.advanceFrame(16_000_000L + k * 100_000_000L)
        assertEquals(1016L, vm.state.value.elapsedMs)
        assertEquals(16, vm.state.value.active?.y)
        assertEquals(0L, vm.state.value.score)
    }
    @Test
    fun gameOverIsRecordedOnceAndItsSummaryIsPublished() {
        val records = FakeRecords(summary = GameOverSummary.Score(4))
        val vm = newViewModel(records)
        var nanos = vm.playToGameOver()

        // Whatever can still reach a finished game: more frames, more inputs, another start, pause.
        repeat(3) {
            vm.onInput(Input.HardDrop)
            nanos += 16_000_000L
            vm.advanceFrame(nanos)
        }
        vm.start()
        vm.pause()
        vm.resume()

        assertEquals(1, records.calls.size)
        assertEquals(GameOverSummary.Score(4), vm.gameOverSummary.value)
    }

    @Test
    fun oneFinishedGameIsCountedOnceInTheStatistics() = runTest {
        val recorded = mutableListOf<GameMode>()
        val highScores = object : HighScoreStore {
            override val scores = MutableStateFlow(emptyList<HighScore>())

            override suspend fun submit(score: HighScore): Int = 1
        }
        val sprintTimes = object : SprintTimeStore {
            override val times = MutableStateFlow(emptyList<SprintResult>())

            override suspend fun submit(result: SprintResult): Int = error("a Marathon has no time")
        }
        val vm = newViewModel(StoredGameRecords(highScores, emptySavedGames(), sprintTimes, recordingStats(recorded), noDailyScores()))
        // Two collectors of the events, as after a recreated screen.
        val first = collectEvents(vm)
        val second = collectEvents(vm)
        var nanos = vm.playToGameOver()
        repeat(3) {
            nanos += 16_000_000L
            vm.advanceFrame(nanos)
        }
        vm.start()
        vm.pause()
        vm.resume()

        assertEquals(first, second)
        assertEquals(listOf(GameMode.MARATHON), recorded)
    }

    @Test
    fun theRecordGetsTheConfigAndTheFinalSnapshotOfTheFinishedGame() {
        val configs = mutableListOf(GameConfig(seed = 42), GameConfig(seed = 7, startLevel = 2))
        val records = FakeRecords()
        val vm = GameViewModel(configFactory = { configs.removeAt(0) }, records = records)
        val nanos = vm.playToGameOver()
        assertEquals(Record(GameConfig(seed = 42), vm.state.value, GameOverReason.BLOCK_OUT), records.calls.single())

        vm.restart()
        vm.dropUntilGameOver(nanos)

        assertEquals(GameConfig(seed = 7, startLevel = 2), records.calls[1].config)
        assertEquals(vm.state.value, records.calls[1].final)
    }

    @Test
    fun theRecordedSnapshotIsTheOneAfterTheLastFrame() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.start()
        vm.advanceFrame(0)
        // The whole game in one frame, so the snapshot before it still has score 0.
        repeat(60) { vm.onInput(Input.HardDrop) }
        vm.advanceFrame(16_000_000L)

        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
        assertTrue(vm.state.value.score > 0)
        assertEquals(vm.state.value, records.calls.single().final)
    }

    /**
     * Plays [script] on a game of [config], one piece per frame: the moves of an entry (`l`, `r` one
     * column; `c`, `w` rotate clockwise or counterclockwise), then a hard drop. Returns the reason of
     * the game's [GameEvent.GameOver] event and the reason that was recorded.
     */
    private fun TestScope.reasonsOf(config: GameConfig, script: List<String>): Pair<GameOverReason, GameOverReason> {
        val records = FakeRecords()
        val vm = GameViewModel(configFactory = { config }, records = records)
        val events = collectEvents(vm)
        vm.start()
        vm.advanceFrame(0)
        script.forEachIndexed { index, moves ->
            assertEquals(GameStatus.PLAYING, vm.state.value.status, "over before piece $index")
            moves.forEach { move -> inputsFor(move).forEach(vm::onInput) }
            vm.onInput(Input.HardDrop)
            vm.advanceFrame((index + 1) * 16_000_000L)
        }
        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
        return events.filterIsInstance<GameEvent.GameOver>().single().reason to records.calls.single().reason
    }

    private fun inputsFor(move: Char): List<Input> = when (move) {
        'l' -> listOf(Input.MoveLeftPressed, Input.MoveLeftReleased)
        'r' -> listOf(Input.MoveRightPressed, Input.MoveRightReleased)
        'c' -> listOf(Input.RotateCw)
        'w' -> listOf(Input.RotateCcw)
        else -> error("unknown move $move")
    }

    @Test
    fun aBlockOutIsRecordedAsABlockOut() = runTest {
        val (event, recorded) = reasonsOf(GameConfig(seed = 42), List(11) { "" })

        assertEquals(GameOverReason.BLOCK_OUT, event)
        assertEquals(event, recorded)
    }

    @Test
    fun aLockOutIsRecordedAsALockOut() = runTest {
        val script = ",wr,l,wr,w,rrcc,l,ccwr,cll,wrr,ll,cc,wl,wrr,rr,cc".split(",")

        val (event, recorded) = reasonsOf(GameConfig(seed = 42), script)

        assertEquals(GameOverReason.LOCK_OUT, event)
        assertEquals(event, recorded)
    }

    @Test
    fun aSprintThatReachesItsGoalIsRecordedAsGoalReached() = runTest {
        // Four pieces that fill the bottom row.
        val config = GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 1)

        val (event, recorded) = reasonsOf(config, listOf("lllll", "", "rrr", "cccrrrrr"))

        assertEquals(GameOverReason.GOAL_REACHED, event)
        assertEquals(event, recorded)
    }

    @Test
    fun noResultIsRecordedBeforeGameOver() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.start()
        vm.advanceFrame(0)
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(16_000_000L)
        vm.pause()
        vm.restart()

        assertTrue(records.calls.isEmpty())
        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)
    }

    @Test
    fun theSummaryIsNoneUntilTheRecordAnswers() {
        val gate = CompletableDeferred<Unit>()
        val vm = newViewModel(FakeRecords(gate = gate))
        vm.playToGameOver()
        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)

        gate.complete(Unit)

        assertEquals(GameOverSummary.Score(1), vm.gameOverSummary.value)
    }

    @Test
    fun restartClearsTheSummaryAndRecordsNothing() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.playToGameOver()
        assertEquals(GameOverSummary.Score(1), vm.gameOverSummary.value)

        vm.restart()
        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)
        vm.restart()

        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)
        assertEquals(1, records.calls.size)
    }

    @Test
    fun everyFinishedGameIsRecorded() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        var nanos = vm.playToGameOver()
        vm.restart()
        nanos = vm.dropUntilGameOver(nanos)

        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
        assertEquals(2, records.calls.size)
        assertEquals(GameOverSummary.Score(1), vm.gameOverSummary.value)
    }

    @Test
    fun aSummaryThatArrivesAfterPlayAgainIsNotShownInTheNewGame() {
        val gate = CompletableDeferred<Unit>()
        val records = FakeRecords(gate = gate)
        val vm = newViewModel(records)
        vm.playToGameOver()

        vm.restart()
        gate.complete(Unit)

        assertEquals(1, records.completed)
        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)
    }

    @Test
    fun aSummaryOfTheFirstGameIsNotShownForTheSecond() {
        val firstGate = CompletableDeferred<Unit>()
        val records = FakeRecords(gate = firstGate)
        val vm = newViewModel(records)
        val nanos = vm.playToGameOver()
        vm.restart()
        records.gate = CompletableDeferred()
        vm.dropUntilGameOver(nanos)

        firstGate.complete(Unit)

        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)
    }

    @Test
    fun leavingTheScreenRightAfterGameOverStillRecordsTheGame() {
        // A main dispatcher that only queues: the record must not depend on getting a turn before the cancel.
        val main = StandardTestDispatcher()
        Dispatchers.setMain(main)
        val gate = CompletableDeferred<Unit>()
        val records = FakeRecords(gate = gate)
        val vm = newViewModel(records)
        vm.playToGameOver()

        // What clearing the ViewModel does when "Menu" pops the game.
        vm.viewModelScope.cancel()
        gate.complete(Unit)
        main.scheduler.advanceUntilIdle()

        assertEquals(1, records.completed)
    }

    @Test
    fun aFailedWriteLeavesNoSummaryAndTheGamePlaysOn() = runTest {
        // Inside runTest, so an exception that escapes viewModelScope fails the test.
        var submits = 0
        val store = object : HighScoreStore {
            override val scores = MutableStateFlow(emptyList<HighScore>())

            override suspend fun submit(score: HighScore): Int {
                submits++
                throw IOException("disk full")
            }
        }
        val savedGames = object : SavedGameStore {
            override val hasSavedGame: Flow<Boolean> = flowOf(false)

            override suspend fun save(game: SavedGame) = Unit

            override suspend fun load(): SavedGame? = null

            override suspend fun clear() = Unit
        }
        val sprintTimes = object : SprintTimeStore {
            override val times = MutableStateFlow(emptyList<SprintResult>())

            override suspend fun submit(result: SprintResult): Int = error("a Marathon has no time")
        }
        val vm = newViewModel(StoredGameRecords(store, savedGames, sprintTimes, recordingStats(mutableListOf()), noDailyScores()))
        vm.playToGameOver()

        assertEquals(1, submits)
        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)
        vm.restart()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
    }

    @Test
    fun otherFailuresOfTheRecordAreNotSwallowed() {
        val failure = assertFailsWith<IllegalStateException> {
            runTest { newViewModel(FakeRecords(failure = IllegalStateException("bug"))).playToGameOver() }
        }

        assertEquals("bug", failure.message)
    }

    @Test
    fun aCancelledRecordIsNotSwallowed() {
        val gate = CompletableDeferred<Unit>()
        val vm = newViewModel(FakeRecords(gate = gate, failure = CancellationException("stopped")))
        vm.playToGameOver()
        val save = vm.viewModelScope.coroutineContext.job.children.single()

        gate.complete(Unit)

        assertTrue(save.isCompleted)
        assertTrue(save.isCancelled)
    }

    @Test
    fun withoutRecordsGameOverHasNoSummary() {
        val vm = newViewModel()
        vm.playToGameOver()

        assertEquals(GameOverSummary.None, vm.gameOverSummary.value)
    }

    @Test
    fun theConfigFactoryGetsNullFirstAndThenTheConfigOfTheReplacedGame() {
        val previous = mutableListOf<GameConfig?>()
        val built = mutableListOf<GameConfig>()
        val vm = GameViewModel(
            configFactory = {
                previous += it
                GameConfig(seed = built.size + 1L).also(built::add)
            },
        )
        assertEquals(listOf<GameConfig?>(null), previous)

        vm.start()
        vm.restart()
        vm.restart()

        assertEquals(3, previous.size)
        assertSame(built[0], previous[1])
        assertSame(built[1], previous[2])
    }

    /** [GameViewModel.runFrameLoop] on a frame clock that the test controls. */
    private class Loop(private val scope: TestScope, private val vm: GameViewModel) {
        private val clock = BroadcastFrameClock()

        init {
            scope.backgroundScope.launch(clock) { vm.runFrameLoop() }
            scope.runCurrent()
        }

        /** True when the loop waits for the next display frame. */
        val asksForFrames: Boolean
            get() {
                scope.runCurrent()
                return clock.hasAwaiters
            }

        fun frame(millis: Long) {
            scope.runCurrent()
            clock.sendFrame(millis * 1_000_000)
            scope.runCurrent()
        }
    }

    /** Starts a game on a running loop and plays 100 ms of it, ending with the frame at 100 ms. */
    private fun TestScope.playingLoop(vm: GameViewModel): Loop {
        vm.start()
        val loop = Loop(this, vm)
        loop.frame(0)
        loop.frame(100)
        assertEquals(100L, vm.state.value.elapsedMs)
        return loop
    }

    /** Drops one piece per frame until the loop has played the game to its end. */
    private fun Loop.dropUntilGameOver(vm: GameViewModel) {
        var millis = 200L
        repeat(200) {
            if (vm.state.value.status == GameStatus.GAME_OVER) return
            vm.onInput(Input.HardDrop)
            frame(millis)
            millis += 16
        }
        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
    }

    /**
     * A loop that starts again long after it stopped: the first frame only sets the clock, so the
     * pause neither moves the piece nor adds to `elapsedMs`, and time runs on from there.
     */
    private fun assertRunsAgainWithoutTheStoppedTime(vm: GameViewModel, loop: Loop) {
        assertTrue(loop.asksForFrames)
        val before = vm.state.value
        loop.frame(60_000)
        assertEquals(before, vm.state.value)
        assertTrue(loop.asksForFrames)
        loop.frame(60_050)
        assertEquals(before.elapsedMs + 50, vm.state.value.elapsedMs)
        loop.frame(60_150)
        assertEquals(before.elapsedMs + 150, vm.state.value.elapsedMs)
    }

    @Test
    fun everyFrameAfterTheFirstAddsItsTime() = runTest {
        val vm = newViewModel()
        // Ends with the first ticked frame. A loop that starts over after it would lose the next one.
        val loop = playingLoop(vm)

        loop.frame(200)
        assertEquals(200L, vm.state.value.elapsedMs)
        loop.frame(300)
        assertEquals(300L, vm.state.value.elapsedMs)
    }

    @Test
    fun noFrameIsRequestedBeforeTheGameStarts() = runTest {
        val vm = newViewModel()
        val loop = Loop(this, vm)
        assertFalse(loop.asksForFrames)

        vm.start()
        assertTrue(loop.asksForFrames)
    }

    @Test
    fun aPauseWithdrawsTheFrameRequest() = runTest {
        val vm = newViewModel()
        val loop = playingLoop(vm)
        assertTrue(loop.asksForFrames)

        vm.pause()

        assertFalse(loop.asksForFrames)
    }

    @Test
    fun noFrameIsRequestedAfterGameOver() = runTest {
        val vm = newViewModel()
        val loop = playingLoop(vm)

        loop.dropUntilGameOver(vm)

        assertFalse(loop.asksForFrames)
    }

    @Test
    fun resumeAsksForFramesAgainAndThePauseDoesNotCount() = runTest {
        val vm = newViewModel()
        val loop = playingLoop(vm)
        vm.pause()
        assertFalse(loop.asksForFrames)

        vm.resume()

        assertRunsAgainWithoutTheStoppedTime(vm, loop)
    }

    @Test
    fun restartFromThePauseAsksForFramesAgain() = runTest {
        val vm = newViewModel()
        val loop = playingLoop(vm)
        vm.pause()
        assertFalse(loop.asksForFrames)

        vm.restart()

        assertRunsAgainWithoutTheStoppedTime(vm, loop)
    }

    @Test
    fun playAgainAsksForFramesAgain() = runTest {
        val vm = newViewModel()
        val loop = playingLoop(vm)
        loop.dropUntilGameOver(vm)
        assertFalse(loop.asksForFrames)

        vm.restart()

        assertRunsAgainWithoutTheStoppedTime(vm, loop)
    }

    @Test
    fun anInputForTheFirstFrameAfterAResumeIsNotHeldBack() = runTest {
        val vm = newViewModel()
        val loop = playingLoop(vm)
        vm.pause()
        loop.asksForFrames
        vm.resume()
        vm.onInput(Input.HardDrop)

        loop.frame(60_000)

        assertEquals(38L, vm.state.value.score)
        assertEquals(100L, vm.state.value.elapsedMs)
    }

    /** The game of [newViewModel] after one hard drop in a 16 ms frame, built beside it. */
    private fun droppedOnce(): Game = Game(GameConfig(seed = 42)).apply {
        start()
        tick(16, listOf(Input.HardDrop))
    }

    private fun GameViewModel.dropOnce() {
        start()
        advanceFrame(0)
        onInput(Input.HardDrop)
        advanceFrame(16_000_000L)
    }

    private fun savedAfterOneDrop(): SavedGame = droppedOnce().apply { pause() }.save()

    @Test
    fun pausingAPlayingGameReportsItsSaveOnce() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.dropOnce()
        assertEquals(emptyList(), records.log)

        // ON_PAUSE, then ON_STOP.
        vm.pause()
        vm.pause()

        assertEquals(listOf<Call>(Call.Paused(savedAfterOneDrop())), records.log)
    }

    @Test
    fun everyPauseOfARunningGameSavesTheStateOfThatMoment() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.dropOnce()
        vm.pause()
        vm.resume()
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(32_000_000L)
        vm.pause()

        val game = droppedOnce()
        val first = game.save()
        game.tick(16, listOf(Input.HardDrop))
        assertEquals(listOf<Call>(Call.Paused(first), Call.Paused(game.save())), records.log)
    }

    @Test
    fun pausingAGameThatIsNotRunningReportsNothing() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.pause()
        assertEquals(emptyList(), records.log)

        vm.playToGameOver()
        vm.pause()

        assertEquals(listOf<Call>(Call.Over), records.log)
    }

    @Test
    fun restartFromPauseAbandonsTheGameOnceAndAPauseOfTheNewGameComesAfter() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.dropOnce()
        vm.pause()

        vm.restart()
        vm.pause()

        val fresh = Game(GameConfig(seed = 42)).apply { start() }.save()
        assertEquals(listOf(Call.Paused(savedAfterOneDrop()), Call.Abandoned, Call.Paused(fresh)), records.log)
    }

    @Test
    fun restartAfterGameOverAlsoAbandons() {
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.playToGameOver()

        vm.restart()

        assertEquals(listOf(Call.Over, Call.Abandoned), records.log)
    }

    @Test
    fun theGameIsAbandonedBeforeTheNewOneStarts() {
        lateinit var vm: GameViewModel
        var shown: GameStatus? = null
        vm = newViewModel(FakeRecords(onAbandon = { shown = vm.state.value.status }))
        vm.dropOnce()
        vm.pause()

        vm.restart()

        assertEquals(GameStatus.PAUSED, shown)
    }

    @Test
    fun theSaveReachesTheRecordsBeforePauseReturns() {
        // A main dispatcher that only queues: the process may be killed before it gets another turn.
        Dispatchers.setMain(StandardTestDispatcher())
        val records = FakeRecords()
        val vm = newViewModel(records)
        vm.dropOnce()

        vm.pause()

        assertEquals(listOf<Call>(Call.Paused(savedAfterOneDrop())), records.log)
    }

    @Test
    fun aSaveStillRunningWhenTheScreenIsLeftCompletes() {
        val main = StandardTestDispatcher()
        Dispatchers.setMain(main)
        val gate = CompletableDeferred<Unit>()
        val records = FakeRecords(writeGate = gate)
        val vm = newViewModel(records)
        vm.dropOnce()
        vm.pause()

        vm.viewModelScope.cancel()
        gate.complete(Unit)
        main.scheduler.advanceUntilIdle()

        assertEquals(1, records.written)
    }

    @Test
    fun anAbandonStillRunningWhenTheScreenIsLeftCompletes() {
        val main = StandardTestDispatcher()
        Dispatchers.setMain(main)
        val gate = CompletableDeferred<Unit>()
        val records = FakeRecords(writeGate = gate)
        val vm = newViewModel(records)
        vm.start()
        vm.restart()

        vm.viewModelScope.cancel()
        gate.complete(Unit)
        main.scheduler.advanceUntilIdle()

        assertEquals(1, records.written)
    }

    @Test
    fun aSavedGameComesBackPausedAndTheFactoryIsNotAskedUntilRestart() {
        val saved = savedAfterOneDrop()
        val asked = mutableListOf<GameConfig?>()
        val records = FakeRecords()
        val vm = GameViewModel(
            configFactory = {
                asked += it
                GameConfig(seed = 7)
            },
            records = records,
            initialGame = saved,
        )
        val expected = droppedOnce().apply { pause() }.snapshot()

        assertEquals(expected, vm.state.value)
        // What the game screen does on opening, and what leaving it again does.
        vm.start()
        vm.pause()
        assertEquals(expected, vm.state.value)
        assertEquals(emptyList(), asked)
        assertEquals(emptyList(), records.log)

        vm.restart()
        assertEquals(listOf<GameConfig?>(saved.config), asked)
        assertEquals(listOf<Call>(Call.Abandoned), records.log)
    }

    @Test
    fun aContinuedGamePlaysOnFromTheSaveAndIsRecorded() {
        val saved = savedAfterOneDrop()
        val records = FakeRecords()
        // Another seed than the saved game's, so a new game in its place would show.
        val vm = GameViewModel(configFactory = { GameConfig(seed = 7) }, records = records, initialGame = saved)

        vm.resume()
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(0)
        vm.advanceFrame(16_000_000L)
        val game = droppedOnce()
        assertEquals(game.tick(16, listOf(Input.HardDrop)).snapshot, vm.state.value)

        vm.dropUntilGameOver(16_000_000L)

        assertEquals(GameConfig(seed = 42), records.calls.single().config)
    }
}
