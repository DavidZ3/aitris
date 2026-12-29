package dev.stackfall.input

/**
 * How far and how fast a finger has to swipe, chosen on the Settings screen (APP.md sections 8 and
 * 10). The factors multiply the values of [GestureThresholds], so a smaller one reacts to less
 * movement. The stored form is the name of the entry.
 *
 * [HIGH] shortens the sideways steps only. Shorter holds and flicks fired on movements that were not
 * meant as one, above all as an accidental hold.
 *
 * @param stepFactor multiplies the distances of a sideways step.
 * @param swipeFactor multiplies the distances and the speed of a hold, soft drop and hard drop.
 */
enum class SwipeSensitivity(val stepFactor: Float, val swipeFactor: Float) {
    LOW(1.3f, 1.3f),
    NORMAL(1f, 1f),
    HIGH(0.75f, 1f),
}
