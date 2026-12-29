package dev.stackfall.data

/** The user's settings, as persisted by [SettingsRepository]. */
data class GameSettings(
    val haptics: Boolean = true,
    val sound: Boolean = true,
    val music: Boolean = true,
    val ghost: Boolean = true,
)
