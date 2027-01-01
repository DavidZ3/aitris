package dev.aitris

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.rules.ActivityScenarioRule
import dev.aitris.data.AppGraph
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Real time for the reads and records that are still under way when a test ends. */
private const val CLOSE_TIMEOUT_MS = 10_000L

/**
 * Ends the [job] of a test's DataStore. A read that is still waiting then would end without a value,
 * and its `first()` would throw, which the app cannot meet: it never closes its store. So the app
 * leaves the screen first, then [openGates] lets held reads and writes go, and the records under way
 * are waited for, which outlive the app's screens. [models] holds the ViewModels when the activity
 * does not.
 */
internal fun <A : ComponentActivity> AndroidComposeTestRule<ActivityScenarioRule<A>, A>.closeAppStore(
    graph: AppGraph,
    job: Job,
    models: ViewModelStore? = null,
    openGates: () -> Unit = {},
) {
    // A test may have left the app, and then there is nothing to take down.
    if (activityRule.scenario.state != Lifecycle.State.DESTROYED) {
        activityRule.scenario.onActivity {
            it.setContentView(View(it))
            it.viewModelStore.clear()
        }
    }
    runOnUiThread { models?.clear() }
    waitForIdle()
    openGates()
    runBlocking {
        withTimeout(CLOSE_TIMEOUT_MS) {
            graph.loadSavedGame()
            job.cancelAndJoin()
        }
    }
}
