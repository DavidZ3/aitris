package dev.stackfall.nav

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stackfall.engine.SavedGame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val OPENED_KEY = "opened"

/** What a game destination opens with: [saved], or a new game when it is null. */
internal data class GameStart(val saved: SavedGame?)

/**
 * Decides what one game destination opens with, once. It lives as long as the destination's game, so
 * a recreated activity finds the same one, while [handle] also survives the death of the process.
 * A new instance that finds its mark in [handle] has therefore lost its game, and must not start
 * another one by itself. See APP.md section 11.
 *
 * @param load reads the saved game to continue, or is null for a destination that starts a new one.
 */
internal class GameRouteViewModel(handle: SavedStateHandle, load: (suspend () -> SavedGame?)?) : ViewModel() {

    /** True when this destination had a game that is gone: the app is to go back to the menu. */
    val restored: Boolean = handle.contains(OPENED_KEY)

    private val _start = MutableStateFlow<GameStart?>(null)

    /** Null while the saved game is loading, and for good when [restored]. */
    val start: StateFlow<GameStart?> = _start.asStateFlow()

    init {
        // Marked at once: the process may die at any moment after this.
        handle[OPENED_KEY] = true
        if (!restored) {
            if (load == null) {
                _start.value = GameStart(saved = null)
            } else {
                viewModelScope.launch { _start.value = GameStart(load()) }
            }
        }
    }
}
