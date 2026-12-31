package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

/** One JSON value under [name]. Missing, unreadable or wrongly typed data reads as [default] (APP.md section 10). */
internal class JsonPreference<T>(
    private val dataStore: DataStore<Preferences>,
    private val name: String,
    private val serializer: KSerializer<T>,
    private val default: T,
) {
    /** A read failure of the whole file counts as empty preferences; other errors propagate. */
    val values: Flow<T> = dataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { decode(it) }

    /** Replaces the value in one transaction. Writes nothing when [transform] returns an equal value. */
    suspend fun update(transform: (T) -> T) {
        dataStore.edit { prefs ->
            val current = decode(prefs)
            val updated = transform(current)
            if (updated != current) {
                prefs[stringPreferencesKey(name)] = json.encodeToString(serializer, updated)
            }
        }
    }

    /** The lookup is by key name, so a value of another type under it reads as missing. */
    private fun decode(prefs: Preferences): T {
        val text = prefs.asMap().entries.firstOrNull { it.key.name == name }?.value as? String
        if (text.isNullOrBlank()) return default
        return try {
            json.decodeFromString(serializer, text)
        } catch (e: IllegalArgumentException) {
            default
        }
    }
}
