package dev.stackfall.nav

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry

/**
 * Wraps a navigation callback of this destination so that it runs [action] only while the entry is
 * RESUMED. The entry drops below RESUMED as soon as a navigation starts, so the second tap of a
 * double tap does nothing. A tap on a screen whose opening transition is still running is ignored
 * too, because its entry is not RESUMED yet.
 */
internal fun NavBackStackEntry.whenResumed(action: () -> Unit): () -> Unit = {
    if (lifecycle.currentState == Lifecycle.State.RESUMED) action()
}
