package dev.stackfall.game

import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.Input

/**
 * Leaves out the drops of a touch that were meant for a piece that has already locked (APP.md
 * section 3, ADR 0022):
 *
 * - A finger that was down when a piece locked does not hard drop the next one, unless it has moved it
 *   sideways.
 * - For [GUARD_MS] after a lock that no hard drop caused, no finger hard drops, and such an old finger
 *   does not slow drop either. One ignored hard drop ends this time, and so does a pause.
 *
 * Every other input counts, and none is delayed. That a slow drop ends with its piece is up to the engine,
 * and that a finger starts only one is up to the gesture
 * ([dev.stackfall.input.GestureController]). Times are game time
 * ([dev.stackfall.engine.GameSnapshot.elapsedMs]).
 */
internal class DropGuard {
    /** When the latest lock was, or null if a hard drop caused it or its time is over early. */
    private var autoLockMs: Long? = null

    /** The current touch was down when the latest piece locked, and has not moved the new one. */
    private var isFromBeforeLock = false

    /** A finger went down. */
    fun onTouchStart() {
        isFromBeforeLock = false
    }

    /** No flick after a pause can be meant for a piece that locked before it. */
    fun onResume() {
        autoLockMs = null
    }

    /** Whether [input] of the current touch reaches the game at [nowMs]. Ask once for each input. */
    fun accepts(input: Input, nowMs: Long): Boolean = when (input) {
        Input.SoftDropPressed -> !isFromBeforeLock || !isJustAfterAutoLock(nowMs)
        Input.HardDrop -> {
            val accepted = !isFromBeforeLock && !isJustAfterAutoLock(nowMs)
            if (!accepted) autoLockMs = null
            accepted
        }
        else -> true
    }

    /**
     * Takes the [events] that the game gave up to [nowMs]. [byTouch] says that they come from an input
     * of the current touch. A step that moved nothing gives no event, and so does not count.
     */
    fun onEvents(events: List<GameEvent>, nowMs: Long, byTouch: Boolean = false) {
        events.forEachIndexed { index, event ->
            when (event) {
                is GameEvent.PieceLocked -> {
                    autoLockMs = if (events.getOrNull(index - 1) is GameEvent.HardDropped) null else nowMs
                    isFromBeforeLock = true
                }
                GameEvent.Moved -> if (byTouch) isFromBeforeLock = false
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
