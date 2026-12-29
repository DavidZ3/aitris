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
 * @property now the time of a record, in milliseconds since the epoch.
 */
class StoredGameRecords(
    private val highScores: HighScoreStore,
    private val now: () -> Long = System::currentTimeMillis,
) : GameRecords {

    private val mutex = Mutex()

    override suspend fun onGameOver(config: GameConfig, final: GameSnapshot, reason: GameOverReason): GameOverSummary =
        inOrder {
            when (config.mode) {
                GameMode.MARATHON -> submitScore(final)
                // A Sprint records a time, not a score (#49), and Zen has nothing to record yet (#50).
                GameMode.SPRINT, GameMode.ZEN -> GameOverSummary.None
            }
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
