package dev.aitris.data

import dev.aitris.input.SwipeSensitivity

/** The levels a Marathon or a Zen game can start at. At the last one pieces fall as fast as they ever do. */
val START_LEVELS = 1..20

/** The user's settings, as persisted by [SettingsRepository]. */
data class GameSettings(
    val haptics: Boolean = true,
    val sound: Boolean = true,
    val music: Boolean = true,
    val ghost: Boolean = true,
    val swipeSensitivity: SwipeSensitivity = SwipeSensitivity.NORMAL,
    val startLevel: Int = START_LEVELS.first,
    val nextPieces: NextPieces = NextPieces.RIGHT,
)
