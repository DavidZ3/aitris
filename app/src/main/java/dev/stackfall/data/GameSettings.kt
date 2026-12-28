package dev.stackfall.data

/** The colour theme of the app. */
enum class ThemeChoice { DUSK, PAPER }

/**
 * The user's settings, as persisted by [SettingsRepository].
 *
 * [dasMs] is the delayed auto-shift in milliseconds (50..300) and [arrMs] the auto-repeat rate
 * in milliseconds (0..100).
 */
data class GameSettings(
    val dasMs: Int = 170,
    val arrMs: Int = 50,
    val haptics: Boolean = true,
    val sound: Boolean = true,
    val music: Boolean = true,
    val ghost: Boolean = true,
    val theme: ThemeChoice = ThemeChoice.DUSK,
)
