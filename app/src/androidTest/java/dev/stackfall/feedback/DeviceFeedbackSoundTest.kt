package dev.stackfall.feedback

import android.media.MediaPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.Cell
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.PieceType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks what [DeviceFeedback] does with the sound effects: when they are heard, and that the music
 * does not take them for another app's sound. The effects are a [FakeSounds], the music a real
 * MediaPlayer with a fake clock, focus and "music active" check.
 */
@RunWith(AndroidJUnit4::class)
class DeviceFeedbackSoundTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val scheduler = FakeScheduler()
    private val focus = FakeAudioFocus()
    private val sounds = FakeSounds()
    private var otherPlaying = false
    private var soundUntil = 0L
    private lateinit var music: Music
    private lateinit var feedback: DeviceFeedback

    private val locked = GameEvent.PieceLocked(PieceType.T, listOf(Cell(0, 0)))
    private val spawned = GameEvent.Spawned(PieceType.I)
    private val over = GameEvent.GameOver(GameOverReason.LOCK_OUT)

    @Before
    fun createFeedback() {
        onMain {
            val active = { otherPlaying || music.isPlaying || scheduler.now() < soundUntil }
            music = Music(context, focus, active, scheduler, prepare = MediaPlayer::prepare)
            feedback = DeviceFeedback(Haptics(RecordingView(context)), music, sounds, scheduler::now)
        }
    }

    @After
    fun release() {
        onMain { feedback.release() }
    }

    @Test
    fun aRunningGameIsHeard() {
        update(GameStatus.PLAYING)
        send(GameEvent.Rotated, locked, spawned)
        assertEquals(listOf(GameEvent.Rotated, locked), sounds.events)
    }

    @Test
    fun nothingIsHeardBeforeTheFirstUpdateNorWhilePaused() {
        send(GameEvent.Rotated)
        update(GameStatus.PLAYING)
        update(GameStatus.PAUSED)
        send(GameEvent.Rotated, locked, spawned)
        assertEquals(emptyList<GameEvent>(), sounds.events)
    }

    @Test
    fun pausingCutsOffTheSoundsAndForgetsTheLockHeldBack() {
        update(GameStatus.PLAYING)
        send(locked)
        val before = sounds.silences
        update(GameStatus.PAUSED)
        assertEquals(before + 1, sounds.silences)

        update(GameStatus.PLAYING)
        send(spawned)
        assertEquals(emptyList<GameEvent>(), sounds.events)
    }

    @Test
    fun leavingTheForegroundDuringAGameCutsOffTheSounds() {
        update(GameStatus.PLAYING)
        val before = sounds.silences
        update(GameStatus.PLAYING, resumed = false)
        assertEquals(before + 1, sounds.silences)
        send(GameEvent.Rotated)
        assertEquals(emptyList<GameEvent>(), sounds.events)
    }

    /** The screen reports "not resumed" and then "resumed" on every change of status. */
    @Test
    fun theGameOverSoundIsNotCutOffWhenTheScreenTakesInTheNewStatus() {
        update(GameStatus.PLAYING)
        val before = sounds.silences
        send(locked, over)
        update(GameStatus.GAME_OVER, resumed = false)
        update(GameStatus.GAME_OVER)
        assertEquals(listOf<GameEvent>(over), sounds.events)
        assertEquals(before, sounds.silences)
    }

    @Test
    fun theSoundSettingReachesTheSoundsAndCanBeTurnedOnAgain() {
        onMain { feedback.apply(GameSettings(sound = false)) }
        assertFalse(sounds.enabled)
        assertEquals(1, sounds.silences)
        onMain { feedback.apply(GameSettings()) }
        assertTrue(sounds.enabled)
    }

    @Test
    fun releaseFreesTheSoundsAndLaterEventsAreDropped() {
        update(GameStatus.PLAYING)
        onMain { feedback.release() }
        send(GameEvent.Rotated)
        assertEquals(1, sounds.releases)
        assertEquals(emptyList<GameEvent>(), sounds.events)
    }

    /** The trap of #165: "Play again" right after the game over sound. */
    @Test
    fun aSoundEffectRightBeforeARestartDoesNotKeepTheMusicOff() {
        update(GameStatus.PLAYING)
        pauseMusicLongAgo()
        send(over)
        soundUntil = scheduler.now() + soundLengthMs(over) + TAIL_MS
        update(GameStatus.PLAYING)
        assertFalse(onMain { music.isPlaying })

        onMain { scheduler.advance(soundLengthMs(over) + OWN_TAIL_MS) }
        assertTrue("the music stayed off", onMain { music.isPlaying })
    }

    @Test
    fun effectsAreHeldBackWhileTheMusicWaitsForThemToEnd() {
        update(GameStatus.PLAYING)
        pauseMusicLongAgo()
        send(over)
        soundUntil = scheduler.now() + soundLengthMs(over) + TAIL_MS
        update(GameStatus.PLAYING)
        sounds.events.clear()

        send(GameEvent.Rotated)
        assertEquals("a new effect would draw out the wait", emptyList<GameEvent>(), sounds.events)
        onMain { scheduler.advance(soundLengthMs(over) + OWN_TAIL_MS) }
        send(GameEvent.Rotated)
        assertEquals(listOf<GameEvent>(GameEvent.Rotated), sounds.events)
    }

    @Test
    fun anotherAppStillKeepsTheMusicOffAfterAnEffect() {
        otherPlaying = true
        update(GameStatus.PLAYING)
        send(GameEvent.Rotated)
        update(GameStatus.PAUSED)
        update(GameStatus.PLAYING)
        onMain { scheduler.advance(OWN_TAIL_MS * 2) }

        assertFalse(onMain { music.isPlaying })
        assertEquals(0, focus.requests)
        assertEquals(0, scheduler.pendingCount)
        // Once the wait is over the effects are heard over the other app again.
        sounds.events.clear()
        send(GameEvent.Rotated)
        assertEquals(listOf<GameEvent>(GameEvent.Rotated), sounds.events)
    }

    /** A sound that did not start, here because Sound is off, is no reason to wait. */
    @Test
    fun aSilentEffectIsNotTakenForOurOwnAudio() {
        onMain { feedback.apply(GameSettings(sound = false)) }
        otherPlaying = true
        update(GameStatus.PLAYING)
        send(GameEvent.Rotated)
        update(GameStatus.PAUSED)
        update(GameStatus.PLAYING)
        assertEquals(0, scheduler.pendingCount)
    }

    /** Ends the game, so that the music stops, and lets its own tail pass. */
    private fun pauseMusicLongAgo() {
        update(GameStatus.GAME_OVER)
        onMain { scheduler.advance(OWN_TAIL_MS * 2) }
    }

    private fun update(status: GameStatus, resumed: Boolean = true) {
        onMain { feedback.update(status, resumed) }
    }

    private fun send(vararg events: GameEvent) {
        onMain { events.forEach(feedback::onEvent) }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private companion object {
        /** How long after its end an effect still reads as active here. */
        const val TAIL_MS = 300L
    }
}
