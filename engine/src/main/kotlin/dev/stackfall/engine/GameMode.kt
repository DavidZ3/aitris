package dev.stackfall.engine

/** The rules a game is played by (ENGINE.md section 17). */
enum class GameMode {
    /** Endless play: the level rises every ten lines and the game ends on a top-out. */
    MARATHON,

    /** Clear [GameConfig.sprintGoal] lines as fast as possible; the level never rises. */
    SPRINT,

    /** Not implemented yet (issue #50): [GameConfig] refuses it. */
    ZEN,
}
