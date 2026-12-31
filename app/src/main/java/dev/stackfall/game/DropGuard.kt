package dev.stackfall.game

import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.Input

/**
 * Leaves out the drops of a touch that were meant for a piece that has already locked (APP.md
 * section 3, ADR 0022):
 *
 * - A pull down is for one piece. If that piece locks, the finger drops nothing more until it is lifted.
 * - For [GUARD_MS] after a lock that no hard drop caused, a drop comes too late for the piece that locked.
 *   A hard drop is ignored. A pull is ignored as if it had begun before the lock, if the finger was
 *   already down then and has not moved the new piece sideways.
 * - One ignored hard drop ends that time, and so does a pause.
 *
 * Every other input counts, and none is delayed. Times are game time
 * ([dev.stackfall.engine.GameSnapshot.elapsedMs]).
 */
internal class DropGuard {
    /** When the latest lock was, or null if a hard drop caused it or its time is over early. */
    private var autoLockMs: Long? = null

    /** The current touch is in a slow drop. */
    private var isDropping = false

    /** The pull of the current touch was for a piece that has locked. */
    private var isSpent = false

    /** The current touch was down when the latest piece locked, and has not moved the new one. */
    private var isFromBeforeLock = false

    /** A finger went down. */
    fun onTouchStart() {
        isDropping = false
        isSpent = false
        isFromBeforeLock = false
    }

    /** No flick after a pause can be meant for a piece that locked before it. */
    fun onResume() {
        autoLockMs = null
    }

    /** Whether [input] of the current touch reaches the game at [nowMs]. Ask once for each input. */
    fun accepts(input: Input, nowMs: Long): Boolean = when (input) {
        Input.SoftDropPressed -> {
            if (isFromBeforeLock && isJustAfterAutoLock(nowMs)) isSpent = true
            isDropping = !isSpent
            isDropping
        }
        Input.SoftDropReleased -> {
            isDropping = false
            true
        }
        Input.HardDrop -> {
            val accepted = !isSpent && !isJustAfterAutoLock(nowMs)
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
                    isSpent = isSpent || isDropping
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
