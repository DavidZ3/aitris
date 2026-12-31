package dev.stackfall.game

import dev.stackfall.data.epochDay
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode

/**
 * The config of a new game: the mode of the game it replaces, or [mode] for the first one. The seed
 * of a daily game is its day: [today] for the first one, then the day of the game it replaces. Every
 * other game gets a new [seed].
 */
internal fun newGameConfig(
    mode: GameMode,
    previous: GameConfig?,
    today: () -> Long = { epochDay() },
    seed: () -> Long = System::nanoTime,
): GameConfig {
    val next = previous?.mode ?: mode
    return GameConfig(seed = if (next == GameMode.DAILY) previous?.seed ?: today() else seed(), mode = next)
}
