package dev.stackfall

import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.data.SavedGameRepository
import dev.stackfall.data.dataStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.Description
import org.junit.runner.Result
import org.junit.runner.notification.RunListener

private const val CLEAR_TIMEOUT_MS = 10_000L

/**
 * Removes the saved game of the real app before each instrumented test, and after the last one. A test
 * that pauses a game in the real app leaves a save behind, and the menu of a later test would then
 * show "Continue". Registered in `app/build.gradle.kts`.
 */
class ClearSavedGameListener : RunListener() {
    override fun testStarted(description: Description) = clear()

    override fun testRunFinished(result: Result) = clear()

    private fun clear() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        runBlocking { withTimeout(CLEAR_TIMEOUT_MS) { SavedGameRepository(context.dataStore).clear() } }
    }
}
