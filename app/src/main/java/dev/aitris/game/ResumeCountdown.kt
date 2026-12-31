package dev.stackfall.game

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import dev.stackfall.ui.theme.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long each number of the countdown before a resume shows. */
internal const val COUNTDOWN_STEP_MS = 600L

/** The number the countdown starts from. */
private const val COUNTDOWN_FROM = 3

/**
 * The 3-2-1 before a paused game goes on. It is UI state only: the game stays paused until
 * [onDone]. Not saved, so a recreated screen shows the pause overlay again. See APP.md section 6.
 *
 * @param scope runs the countdown, on the main thread.
 * @param onDone called once, after "1" has had its time.
 */
internal class ResumeCountdown(private val scope: CoroutineScope, private val onDone: () -> Unit) {
    private var job: Job? = null

    /** The number to show, or null while no countdown runs. */
    var number: Int? by mutableStateOf(null)
        private set

    /** Starts from the top. Does nothing while a countdown already runs. */
    fun start() {
        if (number != null) return
        number = COUNTDOWN_FROM
        job = scope.launch {
            for (next in COUNTDOWN_FROM downTo 1) {
                number = next
                delay(COUNTDOWN_STEP_MS)
            }
            number = null
            onDone()
        }
    }

    /**
     * Stops a running countdown; [onDone] is not called for it. The job is cancelled right here
     * and not in a later recomposition, which an app in the background may never get.
     */
    fun cancel() {
        job?.cancel()
        number = null
    }
}

/** A [ResumeCountdown] that lives as long as the caller stays composed. */
@Composable
internal fun rememberResumeCountdown(onDone: () -> Unit): ResumeCountdown {
    val scope = rememberCoroutineScope()
    val currentOnDone by rememberUpdatedState(onDone)
    return remember(scope) { ResumeCountdown(scope) { currentOnDone() } }
}

/** The number of the countdown, drawn over the well. It takes no touches. */
@Composable
internal fun CountdownNumber(number: Int, palette: Palette) {
    Text(
        number.toString(),
        modifier = Modifier.testTag("countdown"),
        color = palette.text,
        fontSize = 72.sp,
        lineHeight = 80.sp,
    )
}
