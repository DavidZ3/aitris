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
 * A store that fails with an [IOException] loses that record and gives [GameOverSummary.None].
 *
 * @property highScores the Marathon high score table.
 * @property sprintTimes the Sprint best times.
 * @property now the time of a record, in milliseconds since the epoch.
 */
class StoredGameRecords(
    private val highScores: HighScoreStore,
    private val sprintTimes: SprintTimeStore,
    private val now: () -> Long = System::currentTimeMillis,
) : GameRecords {

    private val mutex = Mutex()

    override suspend fun onGameOver(config: GameConfig, final: GameSnapshot, reason: GameOverReason): GameOverSummary =
        inOrder {
            when (config.mode) {
                GameMode.MARATHON -> submitScore(final)
                GameMode.SPRINT -> submitTime(final, reason)
                // Zen has nothing to record yet (#50).
                GameMode.ZEN -> GameOverSummary.None
            }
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

    /** Runs [body] while no other record is running, and turns a failed write into no summary. */
    private suspend fun inOrder(body: suspend () -> GameOverSummary): GameOverSummary = mutex.withLock {
        try {
            body()
        } catch (e: IOException) {
            GameOverSummary.None
        }
    }
}
