package dev.stackfall.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences

/** The app's repositories, built once per process. */
class AppGraph(dataStore: DataStore<Preferences>, now: () -> Long = System::currentTimeMillis) {
    /** The user's settings. */
    val settings: SettingsRepository = SettingsRepository(dataStore)

    /** The Sprint best times. */
    val sprintTimes: SprintTimeStore = SprintTimesRepository(dataStore)

    /** The Marathon high score table. */
    val highScores: HighScoreStore = HighScoreRepository(dataStore)

    /** The lifetime statistics. */
    val stats: StatsStore = StatsRepository(dataStore)

    /** Where finished games are recorded. */
    val records: GameRecords = StoredGameRecords(highScores, sprintTimes, stats, now)
}

private var processGraph: AppGraph? = null

/** The one [AppGraph] of this process. Main thread only. */
fun Context.appGraph(): AppGraph =
    processGraph ?: AppGraph(applicationContext.dataStore).also { processGraph = it }
