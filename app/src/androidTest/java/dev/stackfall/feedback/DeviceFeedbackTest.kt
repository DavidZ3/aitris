package dev.stackfall.feedback

import android.media.MediaPlayer
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.Cell
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.PieceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks that [DeviceFeedback] forwards each event with a haptic to [Haptics], on a recording view,
 * and hands each setting to its own receiver.
 */
@RunWith(AndroidJUnit4::class)
class DeviceFeedbackTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun musicOffSetsOnlyTheMusic() {
        assertEnabledAfter(GameSettings(music = false), haptics = true, music = false)
    }

    @Test
    fun hapticsOffSetsOnlyTheHaptics() {
        assertEnabledAfter(GameSettings(haptics = false), haptics = false, music = true)
    }

    @Test
    fun soundAndGhostOffChangeNeitherHapticsNorMusic() {
        assertEnabledAfter(GameSettings(sound = false, ghost = false), haptics = true, music = true)
    }

    @Test
    fun settingsTurnedOnAgainTurnBothBackOn() {
        assertEnabledAfter(
            GameSettings(haptics = false, music = false),
            GameSettings(),
            haptics = true,
            music = true,
        )
    }

    /** Applies [settings] in order to a new feedback and checks what its receivers are left with. */
    private fun assertEnabledAfter(vararg settings: GameSettings, haptics: Boolean, music: Boolean) {
        instrumentation.runOnMainSync {
            val deviceHaptics = Haptics(RecordingView(context))
            val deviceMusic = Music(context, FakeAudioFocus(), { false }, prepare = MediaPlayer::prepare)
            val feedback = DeviceFeedback(deviceHaptics, deviceMusic, FakeSounds())
            try {
                settings.forEach(feedback::apply)
                if (haptics) assertTrue("haptics", deviceHaptics.enabled) else assertFalse("haptics", deviceHaptics.enabled)
                if (music) assertTrue("music", deviceMusic.enabled) else assertFalse("music", deviceMusic.enabled)
            } finally {
                feedback.release()
            }
        }
    }

    @Test
    fun everyEventWithAHapticIsForwarded() {
        val view = RecordingView(context)
        val music = Music(context, FakeAudioFocus(), { false }, prepare = MediaPlayer::prepare)
        val feedback = DeviceFeedback(Haptics(view), music, FakeSounds())

        feedback.onEvent(GameEvent.PieceLocked(PieceType.T, listOf(Cell(0, 0))))
        feedback.onEvent(GameEvent.LinesCleared(rows = listOf(0), points = 100, combo = 0, backToBack = false))
        feedback.onEvent(GameEvent.GameOver(GameOverReason.LOCK_OUT))
        feedback.release()

        val lineClear = if (Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        assertEquals(
            listOf(HapticFeedbackConstants.CLOCK_TICK, lineClear, HapticFeedbackConstants.LONG_PRESS),
            view.performed,
        )
    }
}
