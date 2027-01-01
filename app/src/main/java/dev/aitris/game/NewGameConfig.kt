package dev.aitris.game

import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode

/**
 * The config of a new game: the mode and the start level of the game it replaces, or [mode] for the
 * first one, which starts at [startLevel] if the mode lets the player choose. Every game gets a new
 * [seed].
 */
internal fun newGameConfig(
    mode: GameMode,
    previous: GameConfig?,
    startLevel: Int = 1,
    seed: () -> Long = System::nanoTime,
): GameConfig {
    val played = previous?.mode ?: mode
    return GameConfig(seed = seed(), mode = played, startLevel = previous?.startLevel ?: played.startLevel(startLevel))
}

/** [chosen], except in a mode whose times are compared: those always start at level 1. */
private fun GameMode.startLevel(chosen: Int): Int = when (this) {
    GameMode.MARATHON, GameMode.ZEN -> chosen
    GameMode.SPRINT, GameMode.CHEESE -> 1
}
