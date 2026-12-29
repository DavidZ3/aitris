package dev.stackfall.game

import android.media.MediaPlayer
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
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameStatus
import dev.stackfall.feedback.DeviceFeedback
import dev.stackfall.feedback.FakeAudioFocus
import dev.stackfall.feedback.FakeSounds
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.feedback.Haptics
import dev.stackfall.feedback.Music
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks the wiring between [GameScreen] and [Music]: the game status and the screen's lifecycle
 * state start and pause the track, and leaving the screen releases the player. The frame clock is
 * manual and the lifecycle is driven by the test.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenMusicTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })
    private val owner = TestOwner()
    private var shown by mutableStateOf(true)
    private var settings = GameSettings()
    private val focus = FakeAudioFocus()
    private lateinit var music: Music

    @Before
    fun manualClock() {
        composeRule.mainClock.autoAdvance = false
    }

    @Test
    fun playingGameOnAResumedScreenPlaysMusic() {
        showScreen(Lifecycle.State.RESUMED)
        assertTrue(onMain { music.isPlaying })
    }

    /**
     * The game is running before the screen is composed, so that the screen's first status is already
     * PLAYING: settings applied after that update would come too late.
     */
    @Test
    fun musicThatIsOffNeverAsksForTheFocusOfARunningGame() {
        settings = GameSettings(music = false)
        onMain { viewModel.start() }
        showScreen(Lifecycle.State.RESUMED)
        assertEquals(GameStatus.PLAYING, onMain { viewModel.state.value.status })

        assertFalse(onMain { music.isPlaying })
        assertEquals(0, onMain { focus.requests })
    }

    @Test
    fun screenBelowResumedDoesNotPlayUntilResumed() {
        showScreen(Lifecycle.State.STARTED)
        assertFalse(onMain { music.isPlaying })

        moveTo(Lifecycle.State.RESUMED)
        advanceFrames()
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun leavingResumedPausesMusicWithoutWaitingForAFrame() {
        showScreen(Lifecycle.State.RESUMED)

        // No frame is advanced: an app going to the background may not get another one.
        moveTo(Lifecycle.State.STARTED)
        assertFalse(onMain { music.isPlaying })
        assertFalse(onMain { music.holdsFocus })
    }

    @Test
    fun pausingAndResumingTheGamePausesAndResumesMusic() {
        showScreen(Lifecycle.State.RESUMED)

        onMain { viewModel.pause() }
        advanceFrames()
        assertFalse(onMain { music.isPlaying })

        onMain { viewModel.resume() }
        advanceFrames()
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun resumingTheScreenOnAPausedGameStaysSilent() {
        showScreen(Lifecycle.State.RESUMED)
        moveTo(Lifecycle.State.STARTED)
        onMain { viewModel.pause() }

        moveTo(Lifecycle.State.RESUMED)
        assertFalse(onMain { music.isPlaying })
        advanceFrames()
        assertFalse(onMain { music.isPlaying })
    }

    @Test
    fun comingBackToAGamePausedWhileTheScreenWasGoneStaysSilent() {
        showScreen(Lifecycle.State.RESUMED)
        // Below STARTED the screen stops collecting the game state, so its copy still says PLAYING.
        moveTo(Lifecycle.State.CREATED)
        onMain { viewModel.pause() }

        moveTo(Lifecycle.State.RESUMED)
        assertFalse(onMain { music.isPlaying })
        advanceFrames()
        assertFalse(onMain { music.isPlaying })
    }

    @Test
    fun leavingTheScreenReleasesThePlayer() {
        showScreen(Lifecycle.State.RESUMED)
        assertTrue(onMain { music.hasPlayer })

        onMain { shown = false }
        advanceFrames()
        assertFalse(onMain { music.hasPlayer })
        assertFalse(onMain { music.holdsFocus })
    }

    private fun showScreen(state: Lifecycle.State) {
        moveTo(state)
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                if (shown) {
                    GameScreen(
                        onQuit = {},
                        viewModel = viewModel,
                        settings = settings,
                        createFeedback = ::fakeFocusFeedback,
                    )
                }
            }
        }
        advanceFrames()
    }

    private fun fakeFocusFeedback(view: View): GameFeedback {
        music = Music(view.context.applicationContext, focus, { false }, prepare = MediaPlayer::prepare)
        return DeviceFeedback(Haptics(view), music, FakeSounds())
    }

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

    private class TestOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private companion object {
        const val FRAMES = 3
    }
}
