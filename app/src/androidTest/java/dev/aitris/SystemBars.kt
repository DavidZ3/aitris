package dev.stackfall

import android.app.Activity
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

private const val BARS_TIMEOUT_MS = 10_000L
private const val FRAME_MS = 16L
private const val STAYS_MS = 1_500L

/** True when both the status bar and the navigation bar of [this] activity's window are visible. */
private fun Activity.barsVisible(): Pair<Boolean, Boolean> {
    val insets = checkNotNull(ViewCompat.getRootWindowInsets(window.decorView))
    return insets.isVisible(WindowInsetsCompat.Type.statusBars()) to
        insets.isVisible(WindowInsetsCompat.Type.navigationBars())
}

/**
 * Advances the manual clock until both system bars are visible ([visible]) or both are hidden.
 * The system applies a change in real time, so each frame also sleeps.
 */
internal fun ComposeTestRule.awaitSystemBars(activity: Activity, visible: Boolean) {
    val deadline = System.currentTimeMillis() + BARS_TIMEOUT_MS
    var state = runOnUiThread { activity.barsVisible() }
    while (state != (visible to visible)) {
        if (System.currentTimeMillis() > deadline) {
            throw AssertionError("system bars (status, navigation) visible = $state, wanted $visible")
        }
        mainClock.advanceTimeBy(FRAME_MS)
        Thread.sleep(FRAME_MS)
        state = runOnUiThread { activity.barsVisible() }
    }
}

/**
 * Fails if a system bar becomes visible within a while. The wait is in real time, because that is how
 * the system would apply an unwanted show.
 */
internal fun ComposeTestRule.assertSystemBarsStayHidden(activity: Activity) {
    val deadline = System.currentTimeMillis() + STAYS_MS
    while (System.currentTimeMillis() < deadline) {
        mainClock.advanceTimeBy(FRAME_MS)
        Thread.sleep(FRAME_MS)
        val state = runOnUiThread { activity.barsVisible() }
        if (state != (false to false)) {
            throw AssertionError("system bars (status, navigation) became visible: $state")
        }
    }
}

/**
 * Waits, in real time, until [activity] has the window focus and no system bars, and [settled]
 * holds. The bars hide once the window has focus, and only in a frame after that, so each try also
 * advances the manual clock. The insets may read as gone while the bars are still sliding out: a
 * test that needs the final layout checks that in [settled].
 */
internal fun ComposeTestRule.awaitFullScreen(activity: Activity, settled: () -> Boolean = { true }) {
    waitUntil(BARS_TIMEOUT_MS) {
        mainClock.advanceTimeByFrame()
        runOnUiThread { activity.hasNoSystemBars() } && settled()
    }
}

private fun Activity.hasNoSystemBars(): Boolean {
    val insets = ViewCompat.getRootWindowInsets(window.decorView)
    return hasWindowFocus() && insets?.getInsets(WindowInsetsCompat.Type.systemBars()) == Insets.NONE
}
