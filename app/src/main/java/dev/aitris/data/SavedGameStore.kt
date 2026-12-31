package dev.stackfall.data

import dev.stackfall.engine.SavedGame
import kotlinx.coroutines.flow.Flow

/** The one saved game, whatever its mode. */
interface SavedGameStore {
    /** True exactly when [load] would return a game. */
    val hasSavedGame: Flow<Boolean>

    /** Replaces any stored game with [game]. */
    suspend fun save(game: SavedGame)

    /** The stored game, or null when there is none or it cannot be read. */
    suspend fun load(): SavedGame?

    /** Removes the stored game. */
    suspend fun clear()
}
