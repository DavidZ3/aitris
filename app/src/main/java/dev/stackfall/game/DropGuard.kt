package dev.stackfall.game

import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.Input

/**
 * Keeps the drops of a touch on the piece they were meant for (APP.md section 3, ADR 0022):
 *
 * - A touch that began while an earlier piece was in play drops no later one, neither slowly nor hard.
 * - For [GUARD_MS] after a lock that no hard drop caused, a hard drop is ignored: it was meant for
 *   the piece that has just locked by itself.
 *
 * It never delays an input, and compares numbers only when an input or a lock comes. Times are game
 * time ([dev.stackfall.engine.GameSnapshot.elapsedMs]), which stands still during a pause.
 */
internal class DropGuard {
    private var locks = 0
    private var locksAtTouchStart = 0

    /** When the latest lock was, or null if a hard drop caused it or there was none. */
    private var autoLockMs: Long? = null

    /** A finger went down. [queued] are the inputs that the game has yet to apply. */
    fun onTouchStart(queued: List<Input>) {
        locksAtTouchStart = locksAfter(queued)
    }

    /** Whether [input] of the current touch may be added to the [queued] ones, at [nowMs]. */
    fun allows(input: Input, queued: List<Input>, nowMs: Long): Boolean = when (input) {
        Input.SoftDropPressed -> isOnItsPiece(queued)
        Input.HardDrop -> isOnItsPiece(queued) && !isJustAfterAutoLock(queued, nowMs)
        else -> true
    }

    /** Takes the [events] of a frame that ended at [nowMs]. */
    fun onEvents(events: List<GameEvent>, nowMs: Long) {
        events.forEachIndexed { index, event ->
            if (event is GameEvent.PieceLocked) {
                locks++
                autoLockMs = if (events.getOrNull(index - 1) is GameEvent.HardDropped) null else nowMs
            }
        }
    }

    private fun isOnItsPiece(queued: List<Input>): Boolean = locksAtTouchStart == locksAfter(queued)

    private fun isJustAfterAutoLock(queued: List<Input>, nowMs: Long): Boolean {
        val lockMs = autoLockMs ?: return false
        return Input.HardDrop !in queued && nowMs - lockMs < GUARD_MS
    }

    /** Each queued hard drop locks a piece before anything behind it in the queue is applied. */
    private fun locksAfter(queued: List<Input>): Int = locks + queued.count { it == Input.HardDrop }

    private companion object {
        /** How long a hard drop is ignored after an automatic lock. To be tuned on the phone. */
        const val GUARD_MS = 200L
    }
}
