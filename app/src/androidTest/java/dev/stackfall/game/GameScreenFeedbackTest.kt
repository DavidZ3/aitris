package dev.stackfall.game

import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.feedback.GameFeedback
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks what [GameScreen] tells its [GameFeedback], with a recording fake: the events, the game
 * status with the screen's lifecycle state, the settings, the release, and a change of view. The
 * frame clock is manual and the lifecycle is driven by the test.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenFeedbackTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })
    private val owner = TestOwner()
    private val feedback = RecordingFeedback()
    private val replacement = RecordingFeedback()
    private var replacedView by mutableStateOf<View?>(null)
    private var created = 0
    private var shown by mutableStateOf(true)
    private var settings by mutableStateOf(FIRST_SETTINGS)
    private val testScope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun showScreen() {
        composeRule.mainClock.autoAdvance = false
        moveTo(Lifecycle.State.RESUMED)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides owner,
                LocalView provides (replacedView ?: LocalView.current),
            ) {
                if (shown) {
                    GameScreen(
                        onQuit = {},
                        viewModel = viewModel,
                        settings = settings,
                        createFeedback = ::createFeedback,
                    )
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
    fun applyComesFirstBeforeAnyUpdateAndEvent() {
        play(Input.HardDrop)

        val calls = onMain { feedback.calls.toList() }
        assertEquals(Call.Apply(FIRST_SETTINGS), calls.first())
        assertEquals(1, calls.count { it is Call.Apply })
        assertTrue("no update: $calls", calls.any { it is Call.Update })
        assertTrue("no event: $calls", calls.any { it is Call.Event })
    }

    @Test
    fun applyIsNotRepeatedWhileTheSettingsStayTheSame() {
        // A change of the status recomposes the screen; falling alone does not.
        onMain { viewModel.pause() }
        advanceFrames()
        onMain { viewModel.resume() }
        advanceFrames()
        // An equal copy is no change.
        onMain { settings = FIRST_SETTINGS.copy() }
        advanceFrames()

        assertEquals(listOf(FIRST_SETTINGS), applied(feedback))
    }

    @Test
    fun changedSettingsAreAppliedOnceToTheSameFeedback() {
        val changed = GameSettings(music = false, ghost = false)

        onMain { settings = changed }
        advanceFrames()
        assertEquals(listOf(FIRST_SETTINGS, changed), applied(feedback))

        onMain { settings = FIRST_SETTINGS }
        advanceFrames()
        assertEquals(listOf(FIRST_SETTINGS, changed, FIRST_SETTINGS), applied(feedback))
        assertEquals(1, onMain { created })
    }

    @Test
    fun aNewFeedbackGetsTheSettingsBeforeAnythingElse() {
        onMain { replacedView = View(instrumentation.targetContext) }
        advanceFrames()
        play(Input.HardDrop)

        val calls = onMain { replacement.calls.toList() }
        assertEquals(Call.Apply(FIRST_SETTINGS), calls.first())
        assertEquals(listOf(FIRST_SETTINGS), applied(replacement))
        assertTrue("no update: $calls", calls.any { it is Call.Update })
        assertTrue("no event: $calls", calls.any { it is Call.Event })
    }

    @Test
    fun everyEventReachesFeedbackOnceAndInOrder() {
        val emitted = recordFromHere()

        play(Input.MoveLeftPressed, Input.MoveLeftReleased, Input.HardDrop)
        play(Input.HardDrop)
        play(Input.RotateCw, Input.Hold)

        val kinds = onMain { emitted.map { it.javaClass.simpleName } }
        val drop = listOf("HardDropped", "PieceLocked", "Spawned")
        assertEquals(listOf("Moved") + drop + drop + listOf("Rotated", "Held", "Spawned"), kinds)
        assertEquals(onMain { emitted.toList() }, onMain { feedback.events.toList() })
    }

    @Test
    fun lineClearAndGameOverReachFeedbackToo() {
        val emitted = recordFromHere()

        // With seed 1, these columns fill the bottom row with the first five pieces.
        for (shift in listOf(-5, 0, -1, -1, 3)) {
            val press = if (shift < 0) Input.MoveLeftPressed else Input.MoveRightPressed
            val release = if (shift < 0) Input.MoveLeftReleased else Input.MoveRightReleased
            val moves = List(abs(shift)) { listOf(press, release) }.flatten()
            play(*(moves + Input.HardDrop).toTypedArray())
        }
        var drops = 0
        while (onMain { viewModel.state.value.status } != GameStatus.GAME_OVER && drops++ < MAX_DROPS) {
            play(Input.HardDrop)
        }

        assertEquals(1, onMain { emitted.count { it is GameEvent.LinesCleared } })
        assertEquals(1, onMain { emitted.count { it is GameEvent.GameOver } })
        assertEquals(onMain { emitted.toList() }, onMain { feedback.events.toList() })
    }

    @Test
    fun aNewViewReleasesTheOldFeedbackAndMovesEverythingToTheNewOne() {
        onMain { replacedView = View(instrumentation.targetContext) }
        advanceFrames()

        assertEquals(2, onMain { created })
        assertEquals(1, onMain { feedback.releases })
        assertEquals(0, onMain { replacement.releases })
        assertEquals(GameStatus.PLAYING to true, onMain { replacement.updates.last() })

        onMain {
            feedback.events.clear()
            replacement.events.clear()
        }
        val emitted = recordFromHere()
        play(Input.HardDrop)
        assertEquals(onMain { emitted.toList() }, onMain { replacement.events.toList() })
        assertEquals(emptyList<GameEvent>(), onMain { feedback.events.toList() })

        onMain { shown = false }
        advanceFrames()
        assertEquals(1, onMain { feedback.releases })
        assertEquals(1, onMain { replacement.releases })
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
        val update = onMain {
            owner.registry.currentState = Lifecycle.State.STARTED
            feedback.updates.last()
        }
        assertEquals(GameStatus.PLAYING to false, update)

        moveTo(Lifecycle.State.RESUMED)
        advanceFrames()
        // Leaving the foreground paused the game (APP.md section 6), so it comes back paused.
        assertEquals(GameStatus.PAUSED to true, lastUpdate())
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

    /** Records what the view model emits from now on, and forgets what [feedback] saw before. */
    private fun recordFromHere(): List<GameEvent> {
        val emitted = mutableListOf<GameEvent>()
        onMain {
            feedback.events.clear()
            testScope.launch { viewModel.events.collect { emitted += it } }
        }
        return emitted
    }

    private fun play(vararg inputs: Input) {
        onMain { inputs.forEach(viewModel::onInput) }
        advanceFrames()
    }

    private fun createFeedback(@Suppress("UNUSED_PARAMETER") view: View): GameFeedback {
        created++
        return if (created == 1) feedback else replacement
    }

    private fun lastUpdate(): Pair<GameStatus, Boolean> = onMain { feedback.updates.last() }

    private fun applied(recording: RecordingFeedback): List<GameSettings> =
        onMain { recording.calls.filterIsInstance<Call.Apply>().map { it.settings } }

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

    /** One call to the feedback, so that a test can check the order of the calls. */
    private sealed interface Call {
        data class Apply(val settings: GameSettings) : Call
        data object Update : Call
        data object Event : Call
    }

    private class RecordingFeedback : GameFeedback {
        val calls = mutableListOf<Call>()
        val events = mutableListOf<GameEvent>()
        val updates = mutableListOf<Pair<GameStatus, Boolean>>()
        var releases = 0

        override fun apply(settings: GameSettings) {
            calls += Call.Apply(settings)
        }

        override fun onEvent(event: GameEvent) {
            calls += Call.Event
            events += event
        }

        override fun update(status: GameStatus, resumed: Boolean) {
            calls += Call.Update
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
        const val MAX_DROPS = 40

        /** Not the default, so a screen that applies the default instead is noticed. */
        val FIRST_SETTINGS = GameSettings(haptics = false, sound = false)
    }
}
