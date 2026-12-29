package dev.stackfall

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick

/** Test tag of the game playfield, shown on the game screen only. */
internal const val PLAYFIELD_TAG = "playfield"

private const val MAX_FRAMES = 300

/** Real time for the game to appear: its settings load on an IO thread first. */
private const val PLAYFIELD_TIMEOUT_MS = 10_000L

/**
 * Starts a game the way a player does: with the clock under manual control, click "Play" on the menu,
 * then advance frames until the playfield exists. See APP.md section 12.
 */
internal fun ComposeTestRule.startGameFromMenu() {
    mainClock.autoAdvance = false
    onNodeWithText("Play").performClick()
    advanceFramesUntilPlayfield()
}

/**
 * Advances the manual clock until the playfield is shown. The wait is bounded in real time, not in
 * frames, because Compose idling does not wait for the settings to load.
 */
internal fun ComposeTestRule.advanceFramesUntilPlayfield() {
    waitUntil("the playfield", PLAYFIELD_TIMEOUT_MS) {
        mainClock.advanceTimeByFrame()
        isPlayfieldShown()
    }
}

/**
 * Advances the manual clock one frame at a time until [condition] holds, at most [MAX_FRAMES] frames.
 * Fails with [description] in the message when the condition never holds. Reading Compose state
 * inside [condition] should go through `runOnUiThread`.
 */
internal fun ComposeTestRule.advanceFramesUntil(description: String, condition: () -> Boolean) {
    repeat(MAX_FRAMES) {
        if (condition()) return
        mainClock.advanceTimeByFrame()
        waitForIdle()
    }
    throw AssertionError("$description was not reached after $MAX_FRAMES frames")
}

/** True when the playfield node is in the semantics tree. */
internal fun ComposeTestRule.isPlayfieldShown(): Boolean =
    onAllNodesWithTag(PLAYFIELD_TAG).fetchSemanticsNodes().isNotEmpty()
