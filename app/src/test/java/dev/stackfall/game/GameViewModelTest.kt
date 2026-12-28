package dev.stackfall.game

import androidx.compose.runtime.BroadcastFrameClock
import androidx.lifecycle.viewModelScope
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreStore
import dev.stackfall.engine.ActivePiece
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.engine.PieceType
import dev.stackfall.engine.Rotation
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModelTest {

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * Records each submit. With a [gate], a submit suspends until the gate completes, and only then
     * counts as [saved], as a real write would.
     */
    private class FakeStore(
        private val rank: Int? = 1,
        var gate: CompletableDeferred<Unit>? = null,
        private val failure: Throwable? = null,
    ) : HighScoreStore {
        val submitted = mutableListOf<HighScore>()
        val saved = mutableListOf<HighScore>()
        override val scores = MutableStateFlow(emptyList<HighScore>())

        override suspend fun submit(score: HighScore): Int? {
            submitted += score
            gate?.await()
            failure?.let { throw it }
            saved += score
            return rank
        }
    }

    private fun newViewModel(store: HighScoreStore) =
        GameViewModel(configFactory = { GameConfig(seed = 42) }, highScores = store)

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
    fun gameOverSubmitsTheFinishedGameOnceAndPublishesItsRank() {
        val store = FakeStore(rank = 4)
        val vm = newViewModel(store)
        val before = System.currentTimeMillis()
        var nanos = vm.playToGameOver()
        val after = System.currentTimeMillis()

        // Whatever can still reach a finished game: more frames, more inputs, another start, pause.
        repeat(3) {
            vm.onInput(Input.HardDrop)
            nanos += 16_000_000L
            vm.advanceFrame(nanos)
        }
        vm.start()
        vm.pause()
        vm.resume()

        val submitted = store.submitted.single()
        assertEquals(vm.state.value.score, submitted.score)
        assertEquals(vm.state.value.level, submitted.level)
        assertEquals(vm.state.value.lines, submitted.lines)
        assertTrue(submitted.epochMillis in before..after)
        assertEquals(4, vm.gameOverRank.value)
    }

    @Test
    fun theSubmittedScoreIsTheOneAfterTheLastFrame() {
        val store = FakeStore()
        val vm = newViewModel(store)
        vm.start()
        vm.advanceFrame(0)
        // The whole game in one frame, so the snapshot before it still has score 0.
        repeat(60) { vm.onInput(Input.HardDrop) }
        vm.advanceFrame(16_000_000L)

        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
        assertTrue(vm.state.value.score > 0)
        assertEquals(vm.state.value.score, store.submitted.single().score)
    }

    @Test
    fun nothingIsSubmittedBeforeGameOver() {
        val store = FakeStore()
        val vm = newViewModel(store)
        vm.start()
        vm.advanceFrame(0)
        vm.onInput(Input.HardDrop)
        vm.advanceFrame(16_000_000L)
        vm.pause()
        vm.restart()

        assertTrue(store.submitted.isEmpty())
        assertNull(vm.gameOverRank.value)
    }

    @Test
    fun aGameOutsideTheTableHasNoRank() {
        val store = FakeStore(rank = null)
        val vm = newViewModel(store)
        vm.playToGameOver()

        assertEquals(1, store.submitted.size)
        assertNull(vm.gameOverRank.value)
    }

    @Test
    fun restartClearsTheRankAndSubmitsNothing() {
        val store = FakeStore()
        val vm = newViewModel(store)
        vm.playToGameOver()
        assertEquals(1, vm.gameOverRank.value)

        vm.restart()
        vm.restart()

        assertNull(vm.gameOverRank.value)
        assertEquals(1, store.submitted.size)
    }

    @Test
    fun everyFinishedGameIsSubmitted() {
        val store = FakeStore()
        val vm = newViewModel(store)
        var nanos = vm.playToGameOver()
        vm.restart()
        nanos = vm.dropUntilGameOver(nanos)

        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
        assertEquals(2, store.submitted.size)
        assertEquals(1, vm.gameOverRank.value)
    }

    @Test
    fun aRankThatArrivesAfterPlayAgainIsNotShownInTheNewGame() {
        val gate = CompletableDeferred<Unit>()
        val store = FakeStore(gate = gate)
        val vm = newViewModel(store)
        vm.playToGameOver()

        vm.restart()
        gate.complete(Unit)

        assertEquals(1, store.saved.size)
        assertNull(vm.gameOverRank.value)
    }

    @Test
    fun aRankOfTheFirstGameIsNotShownForTheSecond() {
        val firstGate = CompletableDeferred<Unit>()
        val store = FakeStore(gate = firstGate)
        val vm = newViewModel(store)
        val nanos = vm.playToGameOver()
        vm.restart()
        store.gate = CompletableDeferred()
        vm.dropUntilGameOver(nanos)

        firstGate.complete(Unit)

        assertEquals(GameStatus.GAME_OVER, vm.state.value.status)
        assertNull(vm.gameOverRank.value)
    }

    @Test
    fun leavingTheScreenRightAfterGameOverStillSavesTheScore() {
        // A main dispatcher that only queues: the submit must not depend on getting a turn before the cancel.
        val main = StandardTestDispatcher()
        Dispatchers.setMain(main)
        val gate = CompletableDeferred<Unit>()
        val store = FakeStore(gate = gate)
        val vm = newViewModel(store)
        vm.playToGameOver()

        // What clearing the ViewModel does when "Menu" pops the game.
        vm.viewModelScope.cancel()
        gate.complete(Unit)
        main.scheduler.advanceUntilIdle()

        assertEquals(1, store.saved.size)
    }

    @Test
    fun aFailedWriteLeavesNoRankAndTheGamePlaysOn() = runTest {
        // Inside runTest, so an exception that escapes viewModelScope fails the test.
        val store = FakeStore(failure = IOException("disk full"))
        val vm = newViewModel(store)
        vm.playToGameOver()

        assertEquals(1, store.submitted.size)
        assertNull(vm.gameOverRank.value)
        vm.restart()
        assertEquals(GameStatus.PLAYING, vm.state.value.status)
    }

    @Test
    fun otherFailuresOfTheSubmitAreNotSwallowed() {
        val failure = assertFailsWith<IllegalStateException> {
            runTest { newViewModel(FakeStore(failure = IllegalStateException("bug"))).playToGameOver() }
        }

        assertEquals("bug", failure.message)
    }

    @Test
    fun aCancelledSubmitIsNotSwallowed() {
        val gate = CompletableDeferred<Unit>()
        val vm = newViewModel(FakeStore(gate = gate, failure = CancellationException("stopped")))
        vm.playToGameOver()
        val save = vm.viewModelScope.coroutineContext.job.children.single()

        gate.complete(Unit)

        assertTrue(save.isCompleted)
        assertTrue(save.isCancelled)
    }

    @Test
    fun withoutAStoreGameOverLeavesTheRankNull() {
        val vm = newViewModel()
        vm.playToGameOver()

        assertNull(vm.gameOverRank.value)
    }
}
