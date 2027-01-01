package dev.aitris.game

import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aitris.data.GameOverSummary
import dev.aitris.data.GameRecords
import dev.aitris.data.NoGameRecords
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.SavedGame
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns one [Game] and drives it from the frame clock on the main thread. See APP.md section 3.
 *
 * @property configFactory builds the config for each new game. It gets the config of the game being
 *   replaced, or null for the first one.
 * @property records receives each finished, paused and abandoned game.
 * @param initialGame a saved game to go on with, PAUSED. Without one the first game is new.
 * @param loadBest reads the best score, or for a mode with a goal the best time, that is kept for a mode.
 *   It is asked once for each game, as the game opens. Null when nothing shows it.
 */
class GameViewModel(
    private val configFactory: (previous: GameConfig?) -> GameConfig = { GameConfig(seed = System.nanoTime()) },
    private val records: GameRecords = NoGameRecords,
    initialGame: SavedGame? = null,
    private val loadBest: (suspend (GameMode) -> Long?)? = null,
) : ViewModel() {

    private var game: Game
    private val pending = mutableListOf<Queued>()
    private var dropGuard = DropGuard()
    private val _state: MutableStateFlow<GameSnapshot>
    private val _events = MutableSharedFlow<GameEvent>(extraBufferCapacity = 64)
    private var lastNanos = -1L
    private var remainderNanos = 0L
    private val _gameOverSummary = MutableStateFlow<GameOverSummary>(GameOverSummary.None)
    private val _best = MutableStateFlow<Long?>(null)

    /** The lines or junk rows that end the game; null in a mode without a goal. */
    val goal: Int?
        get() = when (game.config.mode) {
            GameMode.SPRINT -> game.config.sprintGoal
            GameMode.CHEESE -> game.config.cheeseGoal
            GameMode.MARATHON, GameMode.ZEN -> null
        }

    /** Latest snapshot, replaced every frame. */
    val state: StateFlow<GameSnapshot>

    /** Events from the game, in order. Each event is emitted with tryEmit. */
    val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    /** What the records say about the finished game; [GameOverSummary.None] until they have answered. */
    val gameOverSummary: StateFlow<GameOverSummary> = _gameOverSummary.asStateFlow()

    /** The best score or time kept when this game opened; null when there is none. */
    val best: StateFlow<Long?> = _best.asStateFlow()

    init {
        game = initialGame?.let { Game.restore(it) } ?: Game(configFactory(null))
        _state = MutableStateFlow(game.snapshot())
        state = _state.asStateFlow()
        readBest()
    }

    /** Queues [input] to be applied on the next frame. */
    fun onInput(input: Input) {
        pending.add(Queued.Of(input, finger = null))
    }

    /** [finger] went down on the board. Its inputs follow through [onTouchInput]. */
    fun onTouchStart(finger: Long) {
        pending.add(Queued.TouchStart(finger))
    }

    /**
     * Queues [input] of [finger]. When its turn comes on the next frame, a drop that was meant
     * for a piece that has locked is left out (see [DropGuard]).
     */
    fun onTouchInput(finger: Long, input: Input) {
        pending.add(Queued.Of(input, finger))
    }

    /** Starts the game if it is READY. */
    fun start() {
        if (game.status != GameStatus.READY) return
        publish(game.start().events, game.snapshot())
    }

    /**
     * Pauses a PLAYING game and reports it, so that it can be continued later. Inputs queued before or
     * during a pause are dropped, never replayed on resume (ENGINE.md 14.1).
     */
    fun pause() {
        val wasPlaying = game.status == GameStatus.PLAYING
        game.pause()
        _state.value = game.snapshot()
        // ON_PAUSE and ON_STOP both call this; only the call that pauses saves.
        if (wasPlaying) {
            val saved = game.save()
            report { records.onPaused(saved) }
        }
    }

    /**
     * Resumes a PAUSED game. Inputs queued before or during the pause are dropped (ENGINE.md 14.1).
     * In any other state the call changes nothing, and inputs queued for the next frame are kept.
     */
    fun resume() {
        if (game.status == GameStatus.PAUSED) {
            pending.clear()
            dropGuard.onResume()
        }
        game.resume()
        _state.value = game.snapshot()
    }

    /** Abandons the game, replaces it with a new one from [configFactory] and starts that. */
    fun restart() {
        report { records.onAbandoned() }
        pending.clear()
        _gameOverSummary.value = GameOverSummary.None
        dropGuard = DropGuard()
        game = Game(configFactory(game.config))
        readBest()
        publish(game.start().events, game.snapshot())
    }

    /**
     * Runs one frame of work per display frame while the game is PLAYING, and asks for no frames
     * otherwise, so a game that stands still costs no battery. Never returns normally; cancelled when
     * the screen leaves.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun runFrameLoop() {
        state.map { it.status == GameStatus.PLAYING }.distinctUntilChanged().collectLatest { playing ->
            if (!playing) return@collectLatest
            // The time spent stopped must not reach the engine.
            lastNanos = -1L
            // Cancelled by the next change of `playing`, which also withdraws the pending frame.
            while (true) withFrameNanos { advanceFrame(it) }
        }
    }

    /**
     * One frame of work: advances the game by the elapsed time, clamped to 100 ms. The first frame
     * after a start or a stop has no elapsed time: it sets the clock, and applies the queued inputs
     * so that none of them waits for a second frame.
     */
    internal fun advanceFrame(frameTimeNanos: Long) {
        if (lastNanos < 0) {
            lastNanos = frameTimeNanos
            if (pending.isNotEmpty()) tick(0)
            return
        }
        val total = frameTimeNanos - lastNanos + remainderNanos
        lastNanos = frameTimeNanos
        var dtMs = total / 1_000_000
        remainderNanos = total % 1_000_000
        if (dtMs > MAX_FRAME_MS) {
            dtMs = MAX_FRAME_MS
            remainderNanos = 0
        }
        tick(dtMs)
    }

    /** Asks [loadBest] for the game that has just opened. It answers after the records made before. */
    private fun readBest() {
        val load = loadBest ?: return
        val opened = game
        viewModelScope.launch {
            val value = try {
                load(opened.config.mode)
            } catch (ignored: IOException) {
                null
            }
            if (game === opened) _best.value = value
        }
    }

    private fun tick(dtMs: Long) {
        val inputEvents = if (pending.isEmpty()) emptyList() else applyPending()
        val result = game.tick(dtMs)
        dropGuard.onEvents(result.events, result.snapshot.elapsedMs)
        publish(if (inputEvents.isEmpty()) result.events else inputEvents + result.events, result.snapshot)
    }

    /**
     * Applies the queue one by one, without passing any time, which is the same as one tick with all of
     * it (ENGINE.md 14.1). Only so is it known whether a step moved the piece before a drop behind it.
     */
    private fun applyPending(): List<GameEvent> {
        val nowMs = _state.value.elapsedMs
        val events = mutableListOf<GameEvent>()
        for (queued in pending) {
            when (queued) {
                is Queued.TouchStart -> dropGuard.onTouchStart(queued.finger)
                is Queued.Of -> if (queued.finger == null || dropGuard.accepts(queued.finger, queued.input, nowMs)) {
                    val applied = game.tick(0, listOf(queued.input)).events
                    dropGuard.onEvents(applied, nowMs, queued.finger)
                    events += applied
                }
            }
        }
        pending.clear()
        return events
    }

    private fun publish(events: List<GameEvent>, snapshot: GameSnapshot) {
        events.forEach { _events.tryEmit(it) }
        _state.value = snapshot
        val over = events.filterIsInstance<GameEvent.GameOver>().firstOrNull()
        if (over != null) record(snapshot, over.reason)
    }

    /** Records the finished game once. The summary is dropped if a new game has replaced that one in the meantime. */
    private fun record(final: GameSnapshot, reason: GameOverReason) {
        val finished = game
        report {
            val summary = records.onGameOver(finished.config, final, reason)
            if (game === finished) _gameOverSummary.value = summary
        }
    }

    /**
     * Makes a call to [records]. It starts at once and is not cancellable: leaving the screen cancels
     * viewModelScope, and the process may be killed soon after it goes to the background.
     */
    private fun report(call: suspend () -> Unit) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { call() }
        }
    }

    /** What waits for the next frame, in order. */
    private sealed interface Queued {
        /** A finger went down. In the queue, so that it counts from behind a drop that is still waiting. */
        data class TouchStart(val finger: Long) : Queued

        /** [finger] is null for an input that is not a touch. */
        data class Of(val input: Input, val finger: Long?) : Queued
    }

    private companion object {
        const val MAX_FRAME_MS = 100L
    }
}
