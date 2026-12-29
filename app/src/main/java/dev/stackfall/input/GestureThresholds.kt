package dev.stackfall.input

/**
 * The thresholds of [GestureController] that say how far or how fast a swipe has to be, with their
 * values at [SwipeSensitivity.NORMAL]. These are all that sensitivity changes. What tells taps from
 * swipes, slow drops from hard drops and one direction from another are constants of the controller.
 * So is its switch distance from sliding to dropping, which has to stay above the dip of a thumb
 * that turns round. See APP.md section 8.
 */
internal data class GestureThresholds(
    val firstStepCells: Float = 0.4f,
    val stepCells: Float = 0.75f,
    val softDropStartDp: Float = 20f,
    val holdDistanceDp: Float = 32f,
    val flickMinDistanceDp: Float = 28f,
    val flickMinVelocityDpPerS: Float = 300f,
) {
    /** Every value multiplied by the factor [sensitivity] has for it. */
    fun scaledBy(sensitivity: SwipeSensitivity) = GestureThresholds(
        firstStepCells = firstStepCells * sensitivity.stepFactor,
        stepCells = stepCells * sensitivity.stepFactor,
        softDropStartDp = softDropStartDp * sensitivity.swipeFactor,
        holdDistanceDp = holdDistanceDp * sensitivity.swipeFactor,
        flickMinDistanceDp = flickMinDistanceDp * sensitivity.swipeFactor,
        flickMinVelocityDpPerS = flickMinVelocityDpPerS * sensitivity.swipeFactor,
    )
}
