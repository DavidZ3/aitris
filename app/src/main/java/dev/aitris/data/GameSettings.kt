package dev.aitris.data

import dev.aitris.input.SwipeSensitivity

/** The user's settings, as persisted by [SettingsRepository]. */
data class GameSettings(
    val haptics: Boolean = true,
    val sound: Boolean = true,
    val music: Boolean = true,
    val ghost: Boolean = true,
    val swipeSensitivity: SwipeSensitivity = SwipeSensitivity.NORMAL,
)
