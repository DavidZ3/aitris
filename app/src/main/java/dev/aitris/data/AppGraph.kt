package dev.aitris.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dev.aitris.engine.GameMode
import dev.aitris.engine.SavedGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/** The app's repositories, built once per process. */
class AppGraph(
    dataStore: DataStore<Preferences>,
    now: () -> Long = System::currentTimeMillis,
) {
    /** The user's settings. */
    val settings: SettingsRepository = SettingsRepository(dataStore)

    /** The Sprint best times. */
    val sprintTimes: BestTimeStore<SprintResult> = sprintTimesRepository(dataStore)

    /** The Cheese best times. */
    val cheeseTimes: BestTimeStore<CheeseResult> = cheeseTimesRepository(dataStore)

    /** The Marathon high score table. */
    val highScores: HighScoreStore = HighScoreRepository(dataStore)

    /** The lifetime statistics. */
    val stats: StatsStore = StatsRepository(dataStore)

    private val savedGames: SavedGameStore = SavedGameRepository(dataStore)

    private val storedRecords = StoredGameRecords(highScores, savedGames, sprintTimes, cheeseTimes, stats, now)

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

    /**
     * The best score of Marathon, or the best time in milliseconds of a mode with a goal, once the
     * records made so far have been written. Null when there is none; Zen keeps none.
     */
    suspend fun loadBest(mode: GameMode): Long? = storedRecords.afterRecords {
        when (mode) {
            GameMode.MARATHON -> highScores.scores.first().firstOrNull()?.score
            GameMode.SPRINT -> sprintTimes.times.first().firstOrNull()?.elapsedMs
            GameMode.CHEESE -> cheeseTimes.times.first().firstOrNull()?.elapsedMs
            GameMode.ZEN -> null
        }
    }

    /** The game to continue, or null. Read after the records made so far have been written. */
    suspend fun loadSavedGame(): SavedGame? = storedRecords.afterRecords { savedGames.load() }
}

private var processGraph: AppGraph? = null

/** The one [AppGraph] of this process. Main thread only. */
fun Context.appGraph(): AppGraph =
    processGraph ?: AppGraph(applicationContext.dataStore).also { processGraph = it }
