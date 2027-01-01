package dev.aitris.engine

/**
 * The full visible state of a game at one moment.
 *
 * @property active the falling piece, null when READY or GAME_OVER.
 * @property ghost where [active] would land, null when [active] is null.
 * @property next upcoming pieces, soonest first.
 * @property elapsedMs milliseconds of PLAYING time simulated so far.
 * @property stats pieces locked and lines cleared by kind.
 * @property mode the rules the game is played by, [GameConfig.mode].
 * @property gameOverReason why the game ended; set exactly when [status] is [GameStatus.GAME_OVER].
 * @property linesLeft lines still to clear in a mode with a goal, never below 0; null in a mode without one.
 */
data class GameSnapshot(
    val status: GameStatus,
    val board: Board,
    val active: ActivePiece?,
    val ghost: ActivePiece?,
    val hold: PieceType?,
    val holdAvailable: Boolean,
    val next: List<PieceType>,
    val score: Long,
    val level: Int,
    val lines: Int,
    val combo: Int,
    val backToBack: Boolean,
    val elapsedMs: Long,
    val stats: GameStats = GameStats(),
    val mode: GameMode = GameMode.MARATHON,
    val gameOverReason: GameOverReason? = null,
    val linesLeft: Int? = null,
)

/** The snapshot after a call, with the events that happened during it, in order. */
data class TickResult(val snapshot: GameSnapshot, val events: List<GameEvent>)
