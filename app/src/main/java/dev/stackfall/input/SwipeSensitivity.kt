package dev.stackfall.input

/**
 * How far and how fast a finger has to swipe, chosen on the Settings screen (APP.md sections 8 and
 * 10). [factor] multiplies the values of [GestureThresholds], so a smaller one reacts to less
 * movement. The stored form is the name of the entry.
 */
enum class SwipeSensitivity(val factor: Float) {
    LOW(1.3f),
    NORMAL(1f),
    HIGH(0.75f),
}
