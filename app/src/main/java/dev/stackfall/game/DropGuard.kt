package dev.stackfall.game

import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.Input

/**
 * Keeps the drops of a touch on the piece they were meant for (APP.md section 3, ADR 0022):
 *
 * - A touch belongs to the piece it last moved sideways, and until then to the one in play when it
 *   began. It drops no other piece, neither slowly nor hard.
 * - For [GUARD_MS] after a lock that no hard drop caused, a hard drop is ignored: it was meant for
 *   the piece that has just locked by itself.
 *
 * It never delays an input, and compares numbers only when an input or a lock comes. Times are game
 * time ([dev.stackfall.engine.GameSnapshot.elapsedMs]), which stands still during a pause.
 */
internal class DropGuard {
    /** How many pieces have locked, which also numbers the piece in play. */
    private var locks = 0

    /** The number of the piece the current touch belongs to. */
    private var touchPiece = 0

    /** When the latest lock was, or null if a hard drop caused it or there was none. */
    private var autoLockMs: Long? = null

    /** A finger went down. */
    fun onTouchStart() {
        touchPiece = locks
    }

    /** Whether [input] of the current touch may reach the game at [nowMs]. */
    fun allows(input: Input, nowMs: Long): Boolean = when (input) {
        Input.SoftDropPressed -> touchPiece == locks
        Input.HardDrop -> touchPiece == locks && !isJustAfterAutoLock(nowMs)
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
                    locks++
                    autoLockMs = if (events.getOrNull(index - 1) is GameEvent.HardDropped) null else nowMs
                }
                GameEvent.Moved -> if (byTouch) touchPiece = locks
                else -> Unit
            }
        }
    }

    private fun isJustAfterAutoLock(nowMs: Long): Boolean = autoLockMs?.let { nowMs - it < GUARD_MS } ?: false

    private companion object {
        /** How long a hard drop is ignored after an automatic lock. To be tuned on the phone. */
        const val GUARD_MS = 200L
    }
}
