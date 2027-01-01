package dev.aitris.feedback

import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.TSpinKind

/** What a voice can name about one lock. A T-spin without a number of rows cleared none. */
enum class Feat {
    T_SPIN,
    T_SPIN_SINGLE,
    T_SPIN_DOUBLE,
    T_SPIN_TRIPLE,
    MINI_T_SPIN,
    MINI_T_SPIN_SINGLE,
    MINI_T_SPIN_DOUBLE,

    /** Four rows at once. */
    QUAD,

    /** No block was left on the board, whatever cleared the rows. */
    FULL_CLEAR,
}

/**
 * The one thing a voice says about a lock. [backToBack] is true when the clear earned the back-to-back bonus. A
 * voice without words for that ignores it. It is never set for [Feat.FULL_CLEAR].
 */
data class Callout(val feat: Feat, val backToBack: Boolean = false)

/**
 * Turns the events of one lock into at most one [Callout] (ADR 0026): a full clear, else the T-spin, else four
 * rows. Plain clears of one to three rows, combos and level ups have none.
 *
 * It is held back until the engine says how the lock ended, as in [EffectPicker]: [GameEvent.Spawned], or the
 * [GameEvent.GameOver] of a goal that was reached. A game that is lost has no callout.
 */
internal class CalloutPicker {
    private var held: Callout? = null

    /** What to say now that [event] has happened, or null. Pass every event, once and in order. */
    fun pick(event: GameEvent): Callout? {
        when (event) {
            is GameEvent.TSpin -> held = featOf(event)?.let { Callout(it) }
            is GameEvent.LinesCleared -> {
                val clear = held ?: Callout(Feat.QUAD).takeIf { event.rows.size == QUAD_ROWS }
                held = clear?.copy(backToBack = event.backToBack)
            }
            GameEvent.FullClear -> held = Callout(Feat.FULL_CLEAR)
            is GameEvent.Spawned -> return take()
            is GameEvent.GameOver -> return take().takeIf { event.reason == GameOverReason.GOAL_REACHED }
            GameEvent.Moved, GameEvent.Rotated, is GameEvent.HardDropped, is GameEvent.Held, is GameEvent.PieceLocked,
            is GameEvent.JunkAdded, is GameEvent.LevelUp, GameEvent.BoardReset,
            -> Unit
        }
        return null
    }

    /** Forgets what is held back, so that it is never said. */
    fun reset() {
        held = null
    }

    private fun take(): Callout? = held.also { held = null }

    /** A T clears at most three rows, or two as a mini. More counts as that, as in the scoring. */
    private fun featOf(tSpin: GameEvent.TSpin): Feat? = when (tSpin.kind) {
        TSpinKind.NONE -> null
        TSpinKind.FULL -> when (tSpin.lines) {
            0 -> Feat.T_SPIN
            1 -> Feat.T_SPIN_SINGLE
            2 -> Feat.T_SPIN_DOUBLE
            else -> Feat.T_SPIN_TRIPLE
        }
        TSpinKind.MINI -> when (tSpin.lines) {
            0 -> Feat.MINI_T_SPIN
            1 -> Feat.MINI_T_SPIN_SINGLE
            else -> Feat.MINI_T_SPIN_DOUBLE
        }
    }

    private companion object {
        const val QUAD_ROWS = 4
    }
}
