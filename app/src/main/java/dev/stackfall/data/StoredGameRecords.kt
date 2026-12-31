package dev.stackfall.data

import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.SavedGame
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [GameRecords] over the app's stores. Calls take effect one at a time, in the order they were made.
 * A store that fails with an [IOException] loses that write; a lost score gives
 * [GameOverSummary.None].
 *
 * @property highScores the Marathon high score table.
 * @property savedGames the game that can be continued.
 * @property sprintTimes the Sprint best times.
 * @property now the time of a record, in milliseconds since the epoch.
 */
class StoredGameRecords(
    private val highScores: HighScoreStore,
    private val savedGames: SavedGameStore,
    private val sprintTimes: SprintTimeStore,
    private val now: () -> Long = System::currentTimeMillis,
) : GameRecords {

    private val mutex = Mutex()

    /**
     * Records the result, then removes the saved game. These are two writes: a process that dies
     * between them, or a removal that fails, leaves the finished game to be continued.
     */
    override suspend fun onGameOver(config: GameConfig, final: GameSnapshot, reason: GameOverReason): GameOverSummary =
        mutex.withLock {
            val summary = unlessIoFails(GameOverSummary.None) {
                when (config.mode) {
                    GameMode.MARATHON -> submitScore(final)
                    GameMode.SPRINT -> submitTime(final, reason)
                    // Zen has nothing to record yet (#50).
                    GameMode.ZEN -> GameOverSummary.None
                }
            }
            // Also after a failed record: the game is over all the same.
            unlessIoFails(Unit) { savedGames.clear() }
            summary
        }

    override suspend fun onPaused(saved: SavedGame) = mutex.withLock {
        unlessIoFails(Unit) { savedGames.save(saved) }
    }

    override suspend fun onAbandoned() = mutex.withLock {
        unlessIoFails(Unit) { savedGames.clear() }
    }

    /** Runs [read] once every record call made before this one has taken effect. */
    suspend fun <T> afterRecords(read: suspend () -> T): T = mutex.withLock { read() }

    /** Only a Sprint that reached its goal has a time. */
    private suspend fun submitTime(final: GameSnapshot, reason: GameOverReason): GameOverSummary =
        if (reason == GameOverReason.GOAL_REACHED) {
            GameOverSummary.SprintPlace(sprintTimes.submit(SprintResult(final.elapsedMs, now())))
        } else {
            GameOverSummary.None
        }

    private suspend fun submitScore(final: GameSnapshot): GameOverSummary =
        GameOverSummary.Score(highScores.submit(HighScore(final.score, final.level, final.lines, now())))

    /** The result of [write], or [failed] when its store cannot be written. */
    private inline fun <T> unlessIoFails(failed: T, write: () -> T): T =
        try {
            write()
        } catch (e: IOException) {
            failed
        }
}
