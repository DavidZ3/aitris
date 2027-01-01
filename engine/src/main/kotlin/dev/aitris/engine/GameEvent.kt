package dev.aitris.engine

/** Why a game ended. */
enum class GameOverReason {
    /** A newly spawned piece did not fit on the board. */
    BLOCK_OUT,

    /** A piece locked with every cell above the visible area. */
    LOCK_OUT,

    /** A [GameMode.SPRINT] or [GameMode.CHEESE] game reached its goal. */
    GOAL_REACHED,
}

/** Something that happened during [Game.start] or [Game.tick]. */
sealed interface GameEvent {
    /** A new piece of [type] appeared at its spawn position, or one or two rows higher if that was blocked: the first piece from start, the next piece after a lock, or the piece taken from hold. */
    data class Spawned(val type: PieceType) : GameEvent

    /** The active piece moved one column, or slid to the wall for auto-shift. Emitted once per successful move. */
    data object Moved : GameEvent

    /** The active piece rotated, possibly with a wall kick. */
    data object Rotated : GameEvent

    /** The active piece was hard dropped [rows] rows, immediately before it locks. */
    data class HardDropped(val rows: Int) : GameEvent

    /** The active piece of [type] went into the hold slot. */
    data class Held(val type: PieceType) : GameEvent

    /** The active piece of [type] was written to the board. [cells] are its cells before any line clear. */
    data class PieceLocked(val type: PieceType, val cells: List<Cell>) : GameEvent

    /**
     * The piece just locked was a T-spin of [kind] (never [TSpinKind.NONE]) that cleared [lines] rows.
     * Emitted right after [PieceLocked] and before [LinesCleared] (ENGINE.md section 16).
     */
    data class TSpin(val kind: TSpinKind, val lines: Int) : GameEvent

    /**
     * Full rows were removed. [rows] are the heights (y, 0 at the floor) of the cleared rows, ascending,
     * before clearing. [points] include combo, back-to-back and full clear bonuses. [combo] is the combo counter after
     * this lock. [backToBack] is true when this clear itself earned the back-to-back bonus (a quad following
     * another quad), not the chain state in the snapshot.
     */
    data class LinesCleared(val rows: List<Int>, val points: Int, val combo: Int, val backToBack: Boolean) : GameEvent

    /**
     * The rows just removed left no block on the board. Emitted right after [LinesCleared], whose points include
     * the bonus, and before new junk comes in (ENGINE.md sections 12 and 14.4). A [BoardReset] is no full clear.
     */
    data object FullClear : GameEvent

    /**
     * [rows] junk rows came in from below and pushed everything on the board up by as many rows. Emitted at the
     * start of a [GameMode.CHEESE] game and after a lock, just before the next [Spawned] (or the [GameOver] when
     * that piece does not fit). Heights in the events before it ([PieceLocked], [LinesCleared]) are those before
     * the rise (ENGINE.md section 17).
     */
    data class JunkAdded(val rows: Int) : GameEvent

    /**
     * The level rose to [level] on this lock. Emitted after [LinesCleared] and [FullClear], and before the next
     * [Spawned].
     */
    data class LevelUp(val level: Int) : GameEvent

    /**
     * A Zen game would have topped out, so the board was emptied instead and play goes on. [Spawned] of the
     * next active piece follows (ENGINE.md section 17).
     */
    data object BoardReset : GameEvent

    /** The game ended for [reason]. The status is GAME_OVER from this point. */
    data class GameOver(val reason: GameOverReason) : GameEvent
}
