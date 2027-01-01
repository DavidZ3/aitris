package dev.aitris.game

import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode

/**
 * The config of a new game: the mode of the game it replaces, or [mode] for the first one. Every
 * game gets a new [seed].
 */
internal fun newGameConfig(
    mode: GameMode,
    previous: GameConfig?,
    seed: () -> Long = System::nanoTime,
): GameConfig {
    return GameConfig(seed = seed(), mode = previous?.mode ?: mode)
}
