package dev.aitris.engine

/**
 * Settings for one game. See ENGINE.md section 14.
 *
 * @property seed seed for the piece randomizer; the same seed yields the same piece order.
 * @property startLevel level the game starts at.
 * @property dasMs milliseconds a direction must be held before auto-shift repeats.
 * @property arrMs milliseconds between auto-shift repeats.
 * @property lockDelayMs milliseconds a grounded piece waits before locking.
 * @property maxLockResets number of move or rotate resets allowed per piece.
 * @property softDropFactor how many times faster gravity runs while soft drop is held.
 * @property previewSize number of upcoming pieces shown.
 * @property mode the rules the game is played by.
 * @property sprintGoal lines that end a [GameMode.SPRINT] game, at least 1; other modes ignore it.
 * @property cheeseGoal junk rows that end a [GameMode.CHEESE] game, at least 1; other modes ignore it.
 */
data class GameConfig(
    val seed: Long,
    val startLevel: Int = 1,
    val dasMs: Int = 170,
    val arrMs: Int = 50,
    val lockDelayMs: Int = 500,
    val maxLockResets: Int = 15,
    val softDropFactor: Int = 20,
    val previewSize: Int = 5,
    val mode: GameMode = GameMode.MARATHON,
    val sprintGoal: Int = 40,
    val cheeseGoal: Int = 100,
) {
    init {
        require(sprintGoal >= 1) { "sprintGoal must be at least 1, was $sprintGoal" }
        require(cheeseGoal >= 1) { "cheeseGoal must be at least 1, was $cheeseGoal" }
    }
}
