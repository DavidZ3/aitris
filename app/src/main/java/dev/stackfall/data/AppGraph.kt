package dev.stackfall.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dev.stackfall.engine.SavedGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * The app's repositories, built once per process.
 *
 * @property today the current local date as an epoch day, which seeds a new daily game.
 */
class AppGraph(
    dataStore: DataStore<Preferences>,
    now: () -> Long = System::currentTimeMillis,
    val today: () -> Long = { epochDay() },
) {
    /** The user's settings. */
    val settings: SettingsRepository = SettingsRepository(dataStore)

    /** The Sprint best times. */
    val sprintTimes: SprintTimeStore = SprintTimesRepository(dataStore)

    /** The Marathon high score table. */
    val highScores: HighScoreStore = HighScoreRepository(dataStore)

    /** The lifetime statistics. */
    val stats: StatsStore = StatsRepository(dataStore)

    /** The best score of each day of the daily challenge. */
    val dailyScores: DailyScoreStore = DailyScoreRepository(dataStore)

    private val savedGames: SavedGameStore = SavedGameRepository(dataStore)

    private val storedRecords = StoredGameRecords(highScores, savedGames, sprintTimes, stats, dailyScores, now, today)

    /** Where finished, paused and abandoned games are recorded. */
    val records: GameRecords = storedRecords

    /**
     * Whether there is a game to continue. It does not answer before the records made so far have
     * been written, so it never offers a game that has just ended.
     */
    val hasSavedGame: Flow<Boolean> = flow {
        // Unconfined: a collector on the UI dispatcher would keep the records waiting for its next turn.
        withContext(Dispatchers.Unconfined) { storedRecords.afterRecords {} }
        emitAll(savedGames.hasSavedGame)
    }

    /** The game to continue, or null. Read after the records made so far have been written. */
    suspend fun loadSavedGame(): SavedGame? = storedRecords.afterRecords { savedGames.load() }
}

private var processGraph: AppGraph? = null

/** The one [AppGraph] of this process. Main thread only. */
fun Context.appGraph(): AppGraph =
    processGraph ?: AppGraph(applicationContext.dataStore).also { processGraph = it }
