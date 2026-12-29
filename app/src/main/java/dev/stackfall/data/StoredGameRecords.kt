package dev.stackfall.data

import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameSnapshot
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [GameRecords] over the app's stores. Calls take effect one at a time, in the order they were made.
 * A store that fails with an [IOException] loses that write; a lost score or time gives
 * [GameOverSummary.None].
 *
 * @property highScores the Marathon high score table.
 * @property sprintTimes the Sprint best times.
 * @property stats the lifetime statistics, which count every finished game.
 * @property now the time of a record, in milliseconds since the epoch.
 */
class StoredGameRecords(
    private val highScores: HighScoreStore,
    private val sprintTimes: SprintTimeStore,
    private val stats: StatsStore,
    private val now: () -> Long = System::currentTimeMillis,
) : GameRecords {

    private val mutex = Mutex()

    /** Records the mode's result, then the statistics. Either is written also when the other cannot be. */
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
            unlessIoFails(Unit) { stats.record(config.mode, final) }
            summary
        }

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
