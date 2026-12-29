package dev.stackfall.game

import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode

/** The config of a new game: the mode of the game it replaces, or [mode] for the first one; always a new seed. */
internal fun newGameConfig(mode: GameMode, previous: GameConfig?, seed: () -> Long = System::nanoTime): GameConfig =
    GameConfig(seed = seed(), mode = previous?.mode ?: mode)
