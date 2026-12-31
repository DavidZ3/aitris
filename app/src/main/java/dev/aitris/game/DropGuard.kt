package dev.aitris.game

import dev.aitris.engine.GameEvent
import dev.aitris.engine.Input

/**
 * Leaves out the drops of a finger that were meant for a piece that has already locked (APP.md
 * section 3, ADR 0022):
 *
 * - A finger that was down when a piece locked does not hard drop the next one, unless it has moved it
 *   sideways.
 * - For [GUARD_MS] after a lock that no hard drop caused, no finger hard drops, and such an old finger
 *   does not slow drop either. One ignored hard drop ends this time, and so does a pause.
 *
 * Every other input counts, and none is delayed. That a slow drop ends with its piece is up to the engine,
 * and that a finger starts only one is up to the gesture
 * ([dev.aitris.input.GestureController]). Times are game time
 * ([dev.aitris.engine.GameSnapshot.elapsedMs]).
 */
internal class DropGuard {
    /** When the latest lock was, or null if a hard drop caused it or its time is over early. */
    private var autoLockMs: Long? = null

    /** The fingers that went down after the latest piece locked, or have moved the new one. */
    private val newFingers = mutableSetOf<Long>()

    /** [finger] went down. */
    fun onTouchStart(finger: Long) {
        newFingers += finger
    }

    /** No flick after a pause can be meant for a piece that locked before it. */
    fun onResume() {
        autoLockMs = null
    }

    /** Whether [input] of [finger] reaches the game at [nowMs]. Ask once for each input. */
    fun accepts(finger: Long, input: Input, nowMs: Long): Boolean = when (input) {
        Input.SoftDropPressed -> finger in newFingers || !isJustAfterAutoLock(nowMs)
        Input.HardDrop -> {
            val accepted = finger in newFingers && !isJustAfterAutoLock(nowMs)
            if (!accepted) autoLockMs = null
            accepted
        }
        else -> true
    }

    /**
     * Takes the [events] that the game gave up to [nowMs]. [finger] is the one whose input they come from,
     * or null. A step that moved nothing gives no event, and so does not count.
     */
    fun onEvents(events: List<GameEvent>, nowMs: Long, finger: Long? = null) {
        events.forEachIndexed { index, event ->
            when (event) {
                is GameEvent.PieceLocked -> {
                    autoLockMs = if (events.getOrNull(index - 1) is GameEvent.HardDropped) null else nowMs
                    newFingers.clear()
                }
                GameEvent.Moved -> if (finger != null) newFingers += finger
                else -> Unit
            }
        }
    }

    private fun isJustAfterAutoLock(nowMs: Long): Boolean = autoLockMs?.let { nowMs - it < GUARD_MS } ?: false

    private companion object {
        /** How long a drop counts as too late for the piece that locked by itself. To be tuned on the phone. */
        const val GUARD_MS = 200L
    }
}
