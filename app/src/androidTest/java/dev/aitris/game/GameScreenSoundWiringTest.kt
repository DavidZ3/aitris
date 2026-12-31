package dev.aitris.game

import android.media.MediaPlayer
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.data.GameSettings
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.feedback.DeviceFeedback
import dev.aitris.feedback.FakeAudioFocus
import dev.aitris.feedback.FakeSounds
import dev.aitris.feedback.GameFeedback
import dev.aitris.feedback.Haptics
import dev.aitris.feedback.Music
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks that the events and the Sound setting of a real [GameScreen] reach the sound effects
 * through [DeviceFeedback], and that leaving the screen releases them. The frame clock is manual.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenSoundWiringTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })
    private val sounds = FakeSounds()
    private var shown by mutableStateOf(true)

    @Before
    fun manualClock() {
        composeRule.mainClock.autoAdvance = false
    }

    @Test
    fun aLockingPieceIsHeard() {
        showScreen(GameSettings(music = false))
        viewModel.onInput(Input.HardDrop)
        advanceFrames()

        assertTrue(sounds.enabled)
        assertEquals(listOf("PieceLocked"), sounds.events.map { it.javaClass.simpleName })
    }

    @Test
    fun theSoundSettingTurnedOffDisablesTheSounds() {
        showScreen(GameSettings(sound = false, music = false))
        assertFalse(sounds.enabled)
    }

    @Test
    fun pausingCutsOffTheSoundsAndLeavingReleasesThem() {
        showScreen(GameSettings(music = false))
        val before = sounds.silences
        composeRule.runOnIdle { viewModel.pause() }
        advanceFrames()
        assertTrue("not cut off at the pause", sounds.silences > before)
        assertEquals(0, sounds.releases)

        composeRule.runOnIdle { shown = false }
        advanceFrames()
        assertEquals(1, sounds.releases)
        assertEquals(emptyList<GameEvent>(), sounds.events)
    }

    @Test
    fun playingAgainCutsOffTheGameOverSound() {
        showScreen(GameSettings(music = false))
        var drops = 0
        while (viewModel.state.value.status != GameStatus.GAME_OVER && drops++ < MAX_DROPS) {
            viewModel.onInput(Input.HardDrop)
            advanceFrames()
        }
        assertEquals("GameOver", sounds.events.last().javaClass.simpleName)
        val before = sounds.silences

        composeRule.runOnIdle { viewModel.restart() }
        advanceFrames()
        assertTrue("not cut off by the new game", sounds.silences > before)
    }

    private fun showScreen(settings: GameSettings) {
        composeRule.setContent {
            if (shown) {
                GameScreen(onQuit = {}, viewModel = viewModel, settings = settings, createFeedback = ::feedback)
            }
        }
        advanceFrames()
    }

    private fun feedback(view: View): GameFeedback {
        val music = Music(view.context.applicationContext, FakeAudioFocus(), { false }, prepare = MediaPlayer::prepare)
        return DeviceFeedback(Haptics(view), music, sounds)
    }

    private fun advanceFrames() {
        composeRule.waitForIdle()
        repeat(FRAMES) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.waitForIdle()
    }

    private companion object {
        const val FRAMES = 3
        const val MAX_DROPS = 40
    }
}
