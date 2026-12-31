package dev.aitris.input

import dev.aitris.engine.Input
import kotlin.math.abs

/**
 * The fingers on the play area. Each has a [GestureController] of its own, and this class decides which
 * of them count (APP.md section 8, ADR 0023):
 *
 * - Every finger counts as if it were alone, until another one ends its gesture.
 * - A step, a drop or a hold of a finger ends the gestures of all fingers that went down before it. A tap
 *   ends none of them.
 * - Fingers that went down less than [TOGETHER_MS] apart are one touch: the first of them that does
 *   anything, also a tap, ends the others.
 *
 * A finger whose gesture has ended releases its slow drop and does nothing more until it is lifted.
 *
 * Pure Kotlin like the controllers. A finger is named by any number that no other finger on the area has.
 *
 * @param onInput receives every input together with the finger it comes from, in order.
 */
internal class FingerGestures(private val onInput: (finger: Long, input: Input) -> Unit) {
    /** The fingers whose gestures have not ended, in the order they went down. */
    private val active = mutableListOf<Finger>()

    /** Starts the gesture of [finger] at ([x], [y]). [gesture] is a fresh controller for it. */
    fun onDown(finger: Long, gesture: GestureController, x: Float, y: Float, timeMs: Long) {
        val new = Finger(finger, gesture, timeMs)
        active += new
        report(new, gesture.onDown(x, y, timeMs))
    }

    /** Handles a move of [finger] to ([x], [y]). */
    fun onMove(finger: Long, x: Float, y: Float, timeMs: Long) {
        val moved = find(finger) ?: return
        report(moved, moved.gesture.onMove(x, y, timeMs))
    }

    /** Handles the lift of [finger] at ([x], [y]). */
    fun onUp(finger: Long, x: Float, y: Float, timeMs: Long) {
        val lifted = find(finger) ?: return
        report(lifted, lifted.gesture.onUp(x, y, timeMs))
        active -= lifted
    }

    /** Ends the gesture of [finger] without a lift. */
    fun onCancel(finger: Long) {
        find(finger)?.let { end(it) }
    }

    /** Ends the gestures of all fingers without a lift. */
    fun cancelAll() = active.toList().forEach { end(it) }

    private fun find(finger: Long): Finger? = active.firstOrNull { it.id == finger }

    /** Ends the gestures that [inputs] of [by] end, then passes the inputs on. */
    private fun report(by: Finger, inputs: List<Input>) {
        if (inputs.isEmpty()) return
        if (active.size > 1) {
            val isTap = inputs.first() == Input.RotateCw || inputs.first() == Input.RotateCcw
            val older = if (isTap) emptyList() else active.subList(0, active.indexOf(by))
            active.filter { it !== by && (it in older || abs(it.downMs - by.downMs) < TOGETHER_MS) }.forEach { end(it) }
        }
        inputs.forEach { onInput(by.id, it) }
    }

    private fun end(finger: Finger) {
        active -= finger
        finger.gesture.onCancel().forEach { onInput(finger.id, it) }
    }

    private class Finger(val id: Long, val gesture: GestureController, val downMs: Long)

    private companion object {
        /** Two thumbs in turns are further apart than this, two fingers put down at once are closer. To be tuned. */
        const val TOGETHER_MS = 40L
    }
}
