package dev.aitris.feedback

import dev.aitris.R
import dev.aitris.engine.GameEvent

/** The shortest time between two move sounds. Longer than the auto-repeat interval of the engine. */
internal const val MOVE_SOUND_GAP_MS = 80L

/**
 * Chooses which game events are heard, so that one action makes one sound and moves do not chatter.
 *
 * A move and a rotation are heard at once, a move only [MOVE_SOUND_GAP_MS] after the last one heard.
 * A lock or a hold is held back with whatever it brought about until the engine says how the action
 * ended: [GameEvent.Spawned] plays the most important of them (four rows, then level up, then fewer
 * rows, then the lock or hold itself), and [GameEvent.GameOver] plays only itself. The engine emits
 * one of the two after every lock and hold, within the same tick.
 *
 * @param now a monotonic time in milliseconds.
 */
internal class EffectPicker(private val now: () -> Long) {
    private var held: GameEvent? = null
    private var lastMoveAt: Long? = null

    /** The event to play now that [event] has happened, or null. Pass every event, once and in order. */
    fun pick(event: GameEvent): GameEvent? = when (event) {
        GameEvent.Moved -> event.takeIf { moveIsDue() }
        GameEvent.Rotated -> event
        is GameEvent.Held, is GameEvent.PieceLocked, is GameEvent.LinesCleared, is GameEvent.LevelUp -> {
            holdBack(event)
            null
        }
        is GameEvent.Spawned -> held.also { held = null }
        is GameEvent.GameOver -> event.also { held = null }
        is GameEvent.HardDropped, is GameEvent.TSpin, GameEvent.FullClear, is GameEvent.JunkAdded,
        GameEvent.BoardReset,
        -> null
    }

    /** Forgets what is held back, so that it is never heard. */
    fun reset() {
        held = null
    }

    private fun holdBack(event: GameEvent) {
        val current = held
        if (current == null || rank(event) > rank(current)) held = event
    }

    private fun rank(event: GameEvent): Int = when {
        event is GameEvent.LinesCleared && event.rows.size == QUAD_ROWS -> 3
        event is GameEvent.LevelUp -> 2
        event is GameEvent.LinesCleared -> 1
        else -> 0
    }

    private fun moveIsDue(): Boolean {
        val time = now()
        val last = lastMoveAt
        if (last != null && time - last < MOVE_SOUND_GAP_MS) return false
        lastMoveAt = time
        return true
    }

    private companion object {
        const val QUAD_ROWS = 4
    }
}

/** How long the sound for [event] lasts in milliseconds, or 0 when the event is silent. */
internal fun soundLengthMs(event: GameEvent): Long = when (soundFor(event)) {
    R.raw.sfx_move -> 30
    R.raw.sfx_rotate -> 50
    R.raw.sfx_lock -> 60
    R.raw.sfx_hold -> 80
    R.raw.sfx_clear -> 180
    R.raw.sfx_clear4 -> 480
    R.raw.sfx_levelup -> 320
    R.raw.sfx_gameover -> 700
    else -> 0
}
