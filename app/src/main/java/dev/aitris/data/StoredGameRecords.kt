package dev.aitris.data

import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.SavedGame
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [GameRecords] over the app's stores. Calls take effect one at a time, in the order they were made.
 * A store that fails with an [IOException] loses that write; a lost score or time gives
 * [GameOverSummary.None].
 *
 * @property highScores the Marathon high score table.
 * @property savedGames the game that can be continued.
 * @property sprintTimes the Sprint best times.
 * @property stats the lifetime statistics, which count every finished game and every abandoned Zen game with a placed piece.
 * @property dailyScores the best score of each day.
 * @property now the time of a record, in milliseconds since the epoch.
 * @property today the current epoch day. It only chooses the words about a daily game: the day that
 *   is recorded is the seed of that game.
 */
class StoredGameRecords(
    private val highScores: HighScoreStore,
    private val savedGames: SavedGameStore,
    private val sprintTimes: SprintTimeStore,
    private val stats: StatsStore,
    private val dailyScores: DailyScoreStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val today: () -> Long = { epochDay() },
) : GameRecords {

    private val mutex = Mutex()

    /**
     * Records the result and the statistics, then removes the saved game. Each is written also when
     * another cannot be. These are separate writes: a process that dies between them, or a removal
     * that fails, leaves the finished game to be continued.
     */
    override suspend fun onGameOver(config: GameConfig, final: GameSnapshot, reason: GameOverReason): GameOverSummary =
        mutex.withLock {
            val summary = unlessIoFails(GameOverSummary.None) {
                when (config.mode) {
                    GameMode.MARATHON -> submitScore(final)
                    GameMode.SPRINT -> submitTime(final, reason)
                    // A Zen game never ends by itself (#50), so it has no result here.
                    GameMode.ZEN -> GameOverSummary.None
                    // Not offered yet: its own table comes with the app part of #257.
                    GameMode.CHEESE -> GameOverSummary.None
                    GameMode.DAILY -> submitDaily(config.seed, final)
                }
            }
            unlessIoFails(Unit) { stats.record(config.mode, final) }
            // Also after a failed record: the game is over all the same.
            unlessIoFails(Unit) { savedGames.clear() }
            summary
        }

    override suspend fun onPaused(saved: SavedGame) = mutex.withLock {
        unlessIoFails(Unit) { savedGames.save(saved) }
    }

    /** Counts the stored game if it is a Zen game that counts, then removes it, also when it cannot be counted. */
    override suspend fun onAbandoned() = mutex.withLock {
        unlessIoFails(Unit) { countAbandoned() }
        unlessIoFails(Unit) { savedGames.clear() }
    }

    /**
     * A Zen game never ends by itself, so it counts when it is abandoned, unless no piece was placed
     * in it. A Marathon, Sprint or daily game that is abandoned does not count.
     */
    private suspend fun countAbandoned() {
        val saved = savedGames.load() ?: return
        if (saved.config.mode != GameMode.ZEN) return
        val final = Game.restore(saved).snapshot()
        if (final.stats.pieces > 0) stats.record(GameMode.ZEN, final)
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

    private suspend fun submitDaily(day: Long, final: GameSnapshot): GameOverSummary {
        val result = dailyScores.submit(DailyScore(day, final.score, final.lines, final.level))
        return GameOverSummary.Daily(result.best, result.isNewBest, isToday = day == today())
    }

    /** The result of [write], or [failed] when its store cannot be written. */
    private inline fun <T> unlessIoFails(failed: T, write: () -> T): T =
        try {
            write()
        } catch (e: IOException) {
            failed
        }
}
