package dev.stackfall.engine

/** The rules a game is played by (ENGINE.md section 17). */
enum class GameMode {
    /** Endless play: the level rises every ten lines and the game ends on a top-out. */
    MARATHON,

    /** Clear [GameConfig.sprintGoal] lines as fast as possible; the level never rises. */
    SPRINT,

    /** No goal and no game over: a Zen game never tops out. */
    ZEN,

    /** The daily challenge: the rules of [MARATHON]; the app seeds it with the day. */
    DAILY,
}
