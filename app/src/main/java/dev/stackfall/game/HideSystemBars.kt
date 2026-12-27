package dev.stackfall.game

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Hides the status and navigation bars while this composable is shown, and shows them again when it
 * leaves. A swipe from a screen edge brings them back for a moment. They are hidden again whenever
 * the window regains focus (after Home, screen off or a dialog). While one screen replaces another,
 * both can call this for a moment: the bars come back only when the last caller leaves. Does nothing
 * when the context does not belong to an activity. See APP.md section 6.
 */
@Composable
internal fun HideSystemBars() {
    val context = LocalContext.current
    val window = remember(context) { context.findActivity()?.window } ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    val focused = LocalWindowInfo.current.isWindowFocused

    DisposableEffect(controller) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        holders[window] = (holders[window] ?: 0) + 1
        onDispose {
            val others = holders.getValue(window) - 1
            if (others > 0) {
                holders[window] = others
            } else {
                holders.remove(window)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LaunchedEffect(controller, focused) {
        if (focused) controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** How many [HideSystemBars] are composed per window. Main thread only; empty entries are removed. */
private val holders = mutableMapOf<Window, Int>()

/** The activity this context is, or wraps. */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
