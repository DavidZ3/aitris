package dev.stackfall.game

import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.feedback.GameFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks what [GameScreen] tells its [GameFeedback], with a recording fake: the events, the game
 * status with the screen's lifecycle state, and the release. The frame clock is manual and the
 * lifecycle is driven by the test.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenFeedbackTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })
    private val owner = TestOwner()
    private val feedback = RecordingFeedback()
    private var created = 0
    private var shown by mutableStateOf(true)
    private val testScope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun showScreen() {
        composeRule.mainClock.autoAdvance = false
        moveTo(Lifecycle.State.RESUMED)
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                if (shown) {
                    GameScreen(onQuit = {}, viewModel = viewModel, createFeedback = ::createFeedback)
                }
            }
        }
        advanceFrames()
    }

    @After
    fun stopCollecting() {
        testScope.cancel()
    }

    @Test
    fun everyEventReachesFeedbackOnceAndInOrder() {
        // Subscribed after the screen, so both see the same events from here on.
        val emitted = mutableListOf<GameEvent>()
        onMain {
            feedback.events.clear()
            testScope.launch { viewModel.events.collect { emitted += it } }
        }

        onMain {
            viewModel.onInput(Input.MoveLeftPressed)
            viewModel.onInput(Input.MoveLeftReleased)
            viewModel.onInput(Input.HardDrop)
        }
        advanceFrames()
        onMain { viewModel.onInput(Input.HardDrop) }
        advanceFrames()

        val kinds = onMain { emitted.map { it.javaClass.simpleName } }
        val drop = listOf("HardDropped", "PieceLocked", "Spawned")
        assertEquals(listOf("Moved") + drop + drop, kinds)
        assertEquals(onMain { emitted.toList() }, onMain { feedback.events.toList() })
    }

    @Test
    fun updateFollowsPauseAndResumeOfTheGame() {
        assertEquals(GameStatus.PLAYING to true, lastUpdate())

        onMain { viewModel.pause() }
        advanceFrames()
        assertEquals(GameStatus.PAUSED to true, lastUpdate())

        onMain { viewModel.resume() }
        advanceFrames()
        assertEquals(GameStatus.PLAYING to true, lastUpdate())
    }

    @Test
    fun updateFollowsTheLifecycleWithoutWaitingForAFrame() {
        // No frame is advanced: an app going to the background may not get another one.
        moveTo(Lifecycle.State.STARTED)
        assertEquals(GameStatus.PLAYING to false, lastUpdate())

        moveTo(Lifecycle.State.RESUMED)
        advanceFrames()
        assertEquals(GameStatus.PLAYING to true, lastUpdate())
    }

    @Test
    fun releaseIsCalledOnceWhenTheScreenLeaves() {
        onMain { viewModel.pause() }
        advanceFrames()
        moveTo(Lifecycle.State.STARTED)
        moveTo(Lifecycle.State.RESUMED)
        advanceFrames()
        assertEquals(0, onMain { feedback.releases })

        onMain { shown = false }
        advanceFrames()
        assertEquals(1, onMain { feedback.releases })
        assertEquals(1, onMain { created })
    }

    private fun createFeedback(@Suppress("UNUSED_PARAMETER") view: View): GameFeedback {
        created++
        return feedback
    }

    private fun lastUpdate(): Pair<GameStatus, Boolean> = onMain { feedback.updates.last() }

    private fun moveTo(state: Lifecycle.State) {
        onMain { owner.registry.currentState = state }
    }

    private fun advanceFrames() {
        composeRule.waitForIdle()
        repeat(FRAMES) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.waitForIdle()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private class RecordingFeedback : GameFeedback {
        val events = mutableListOf<GameEvent>()
        val updates = mutableListOf<Pair<GameStatus, Boolean>>()
        var releases = 0

        override fun onEvent(event: GameEvent) {
            events += event
        }

        override fun update(status: GameStatus, resumed: Boolean) {
            updates += status to resumed
        }

        override fun release() {
            releases++
        }
    }

    private class TestOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private companion object {
        const val FRAMES = 3
    }
}
