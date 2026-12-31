package dev.aitris.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

/**
 * Wraps a callback of a screen so that it runs [action] only while the screen's [LifecycleOwner], in
 * the app its back stack entry, is RESUMED. The entry drops below RESUMED as soon as a navigation
 * starts, while the screen is still drawn and takes taps as it fades out. So the second tap of a
 * double tap does nothing, and neither does "Restart" behind "Quit to menu". A tap on a screen that
 * is still fading in is deliberately ignored too, because its entry is not RESUMED yet.
 */
internal fun LifecycleOwner.whenResumed(action: () -> Unit): () -> Unit = {
    if (lifecycle.currentState == Lifecycle.State.RESUMED) action()
}
