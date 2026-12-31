package dev.aitris.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore

/**
 * Replaces a damaged preferences file with an empty one, so that values can be stored again. The
 * reads already treat such a file as empty, so nothing readable is lost.
 */
internal val replaceCorruptedPreferences =
    ReplaceFileCorruptionHandler<Preferences> { emptyPreferences() }

/** How the app declares a Preferences DataStore; tests declare theirs with it under another name. */
internal fun appPreferencesDataStore(name: String) =
    preferencesDataStore(name = name, corruptionHandler = replaceCorruptedPreferences)

/**
 * The name of the file with the scores, statistics, settings and saved game
 * (`datastore/stackfall.preferences_pb`). It keeps the old name of the project for good: under any
 * other name the app would open an empty file and leave all of that behind.
 */
internal const val DATA_STORE_NAME = "stackfall"

/**
 * The single Preferences DataStore of the app, always used through the application context.
 * See APP.md section 10.
 */
val Context.dataStore: DataStore<Preferences> by appPreferencesDataStore(DATA_STORE_NAME)
