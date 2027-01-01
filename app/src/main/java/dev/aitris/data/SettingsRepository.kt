package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.aitris.input.SwipeSensitivity
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val HAPTICS_KEY = booleanPreferencesKey("haptics")
private val SOUND_KEY = booleanPreferencesKey("sound")
private val MUSIC_KEY = booleanPreferencesKey("music")
private val GHOST_KEY = booleanPreferencesKey("ghost")
private val SWIPE_SENSITIVITY_KEY = stringPreferencesKey("swipe_sensitivity")
private val START_LEVEL_KEY = intPreferencesKey("start_level")
private val NEXT_PIECES_KEY = stringPreferencesKey("next_pieces")

/** Reads and writes [GameSettings] in a Preferences DataStore. */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    /**
     * The current settings. Emits again whenever any setting changes. A file that cannot be read
     * (an [IOException]) emits the default settings instead of failing the flow.
     */
    val settings: Flow<GameSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { it.toGameSettings() }

    suspend fun setHaptics(value: Boolean) {
        dataStore.edit { it[HAPTICS_KEY] = value }
    }

    suspend fun setSound(value: Boolean) {
        dataStore.edit { it[SOUND_KEY] = value }
    }

    suspend fun setMusic(value: Boolean) {
        dataStore.edit { it[MUSIC_KEY] = value }
    }

    suspend fun setGhost(value: Boolean) {
        dataStore.edit { it[GHOST_KEY] = value }
    }

    suspend fun setSwipeSensitivity(value: SwipeSensitivity) {
        dataStore.edit { it[SWIPE_SENSITIVITY_KEY] = value.name }
    }

    suspend fun setNextPieces(value: NextPieces) {
        dataStore.edit { it[NEXT_PIECES_KEY] = value.name }
    }

    suspend fun setStartLevel(value: Int) {
        dataStore.edit { it[START_LEVEL_KEY] = value }
    }
}

/**
 * Builds [GameSettings] from stored preferences. Each key is read on its own: a missing key or a
 * value of the wrong type gives that key's default, and the other keys are unaffected. Keys that
 * are no longer used are ignored.
 */
internal fun Preferences.toGameSettings(): GameSettings {
    val defaults = GameSettings()
    return GameSettings(
        haptics = booleanOr(HAPTICS_KEY, defaults.haptics),
        sound = booleanOr(SOUND_KEY, defaults.sound),
        music = booleanOr(MUSIC_KEY, defaults.music),
        ghost = booleanOr(GHOST_KEY, defaults.ghost),
        swipeSensitivity = swipeSensitivityOr(defaults.swipeSensitivity),
        startLevel = startLevelOr(defaults.startLevel),
        nextPieces = nextPiecesOr(defaults.nextPieces),
    )
}

/** The value stored under [key] if it is a Boolean, otherwise [default]. */
private fun Preferences.booleanOr(key: Preferences.Key<Boolean>, default: Boolean): Boolean =
    asMap()[key] as? Boolean ?: default

/** The stored start level if it is an Int in [START_LEVELS], otherwise [default]. */
private fun Preferences.startLevelOr(default: Int): Int =
    (asMap()[START_LEVEL_KEY] as? Int)?.takeIf { it in START_LEVELS } ?: default

/** The stored sensitivity if it is the name of one, otherwise [default]. */
private fun Preferences.swipeSensitivityOr(default: SwipeSensitivity): SwipeSensitivity {
    val stored = asMap()[SWIPE_SENSITIVITY_KEY]
    return SwipeSensitivity.entries.firstOrNull { it.name == stored } ?: default
}

/** The stored place of the next pieces if it is the name of one, otherwise [default]. */
private fun Preferences.nextPiecesOr(default: NextPieces): NextPieces {
    val stored = asMap()[NEXT_PIECES_KEY]
    return NextPieces.entries.firstOrNull { it.name == stored } ?: default
}
