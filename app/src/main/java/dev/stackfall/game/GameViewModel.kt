package dev.stackfall.game

import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreStore
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns one [Game] and drives it from the frame clock on the main thread. See APP.md section 3.
 *
 * @property configFactory builds the config for each new game, so [restart] can pick a new seed.
 * @property highScores receives the score of each finished game; null saves nothing.
 */
class GameViewModel(
    private val configFactory: () -> GameConfig = { GameConfig(seed = System.nanoTime()) },
    private val highScores: HighScoreStore? = null,
) : ViewModel() {

    private var game: Game
    private val pending = mutableListOf<Input>()
    private val _state: MutableStateFlow<GameSnapshot>
    private val _events = MutableSharedFlow<GameEvent>(extraBufferCapacity = 64)
    private var lastNanos = -1L
    private var remainderNanos = 0L
    private val _gameOverRank = MutableStateFlow<Int?>(null)

    /** Latest snapshot, replaced every frame. */
    val state: StateFlow<GameSnapshot>

    /** Events from the game, in order. Each event is emitted with tryEmit. */
    val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    /** 1-based high score rank of the finished game, or null while it has none (yet). */
    val gameOverRank: StateFlow<Int?> = _gameOverRank.asStateFlow()

    init {
        game = Game(configFactory())
        _state = MutableStateFlow(game.snapshot())
        state = _state.asStateFlow()
    }

    /** Queues [input] to be applied on the next frame. */
    fun onInput(input: Input) {
        pending.add(input)
    }

    /** Starts the game if it is READY. */
    fun start() {
        if (game.status != GameStatus.READY) return
        publish(game.start().events, game.snapshot())
    }

    /** Pauses a PLAYING game. Inputs queued before or during a pause are dropped, never replayed on resume (ENGINE.md 14.1). */
    fun pause() {
        game.pause()
        _state.value = game.snapshot()
    }

    /**
     * Resumes a PAUSED game. Inputs queued before or during the pause are dropped (ENGINE.md 14.1).
     * In any other state the call changes nothing, and inputs queued for the next frame are kept.
     */
    fun resume() {
        if (game.status == GameStatus.PAUSED) pending.clear()
        game.resume()
        _state.value = game.snapshot()
    }

    /** Replaces the game with a new one from [configFactory] and starts it. */
    fun restart() {
        pending.clear()
        _gameOverRank.value = null
        game = Game(configFactory())
        publish(game.start().events, game.snapshot())
    }

    /** Runs one frame of work per display frame. Never returns normally; cancelled when the screen leaves. */
    suspend fun runFrameLoop() {
        lastNanos = -1L
        while (true) withFrameNanos { advanceFrame(it) }
    }

    /** One frame of work: advances the game by the elapsed time, clamped to 100 ms. */
    internal fun advanceFrame(frameTimeNanos: Long) {
        if (lastNanos < 0) {
            lastNanos = frameTimeNanos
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
        val inputs = pending.toList()
        pending.clear()
        val result = game.tick(dtMs, inputs)
        publish(result.events, result.snapshot)
    }

    private fun publish(events: List<GameEvent>, snapshot: GameSnapshot) {
        events.forEach { _events.tryEmit(it) }
        _state.value = snapshot
        if (events.any { it is GameEvent.GameOver }) saveScore(snapshot)
    }

    /**
     * Submits the finished game once. "Menu" right after game over cancels viewModelScope, so the
     * submit starts at once and is not cancellable. The rank is dropped if a new game has replaced
     * the finished one in the meantime. A failed write leaves the game without a rank.
     */
    private fun saveScore(snapshot: GameSnapshot) {
        val store = highScores ?: return
        val finished = game
        val score = HighScore(snapshot.score, snapshot.level, snapshot.lines, System.currentTimeMillis())
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val rank = try {
                withContext(NonCancellable) { store.submit(score) }
            } catch (e: IOException) {
                null
            }
            if (game === finished) _gameOverRank.value = rank
        }
    }

    private companion object {
        const val MAX_FRAME_MS = 100L
    }
}
