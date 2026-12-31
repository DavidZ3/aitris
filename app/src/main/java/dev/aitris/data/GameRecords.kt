package dev.stackfall.data

import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.SavedGame

/**
 * What a game leaves behind. The ViewModel reports; the implementation decides per mode.
 *
 * Reports take effect one at a time, in the order in which the methods were called. A caller that
 * launches a coroutine for a report keeps that order only if the coroutine reaches the call at once
 * (`CoroutineStart.UNDISPATCHED` on the main thread).
 */
interface GameRecords {
    /** Records a finished game. [final] is its last snapshot. Returns what the game over screen shows. */
    suspend fun onGameOver(config: GameConfig, final: GameSnapshot, reason: GameOverReason): GameOverSummary

    /** Keeps [saved] so that the game can be continued later. */
    suspend fun onPaused(saved: SavedGame)

    /** The stored game, if any, will not be continued: a restart, or a new game from the menu. */
    suspend fun onAbandoned()
}

/** What the game over screen says about the result, beyond the snapshot. */
sealed interface GameOverSummary {
    /** Nothing to add, or not known yet. */
    data object None : GameOverSummary

    /** A Marathon score; [rank] is its place in the high score table, or null when it did not make it. */
    data class Score(val rank: Int?) : GameOverSummary

    /** A Sprint that reached its goal; [place] is null when its time is not in the table. */
    data class SprintPlace(val place: Int?) : GameOverSummary

    /**
     * A daily game: the [best] score of its day, whether this game set it, and whether that day is
     * still today.
     */
    data class Daily(val best: Long, val isNewBest: Boolean, val isToday: Boolean) : GameOverSummary
}

/** Records nothing. */
object NoGameRecords : GameRecords {
    override suspend fun onGameOver(config: GameConfig, final: GameSnapshot, reason: GameOverReason): GameOverSummary =
        GameOverSummary.None

    override suspend fun onPaused(saved: SavedGame) = Unit

    override suspend fun onAbandoned() = Unit
}
