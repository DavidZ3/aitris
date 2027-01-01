package dev.aitris.feedback

import android.media.MediaPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.aitris.data.GameSettings
import dev.aitris.engine.Cell
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameStatus
import dev.aitris.engine.PieceType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks what [DeviceFeedback] does with a [Speaker], which the app does not have yet (ADR 0026): when something
 * is said, and that a voice of a second does not keep the music off. The music is a real MediaPlayer with a fake
 * clock, focus and "music active" check.
 */
@RunWith(AndroidJUnit4::class)
class DeviceFeedbackVoiceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val scheduler = FakeScheduler()
    private val sounds = FakeSounds()
    private val speaker = FakeSpeaker()
    private var otherPlaying = false
    private var soundUntil = 0L
    private lateinit var music: Music
    private lateinit var feedback: DeviceFeedback

    private val locked = GameEvent.PieceLocked(PieceType.I, listOf(Cell(0, 0)))
    private val quad = lines(4)
    private val spawned = GameEvent.Spawned(PieceType.I)
    private val won = GameEvent.GameOver(GameOverReason.GOAL_REACHED)
    private val quadSaid = listOf(Callout(Feat.QUAD))

    @Before
    fun createFeedback() {
        onMain {
            val active = { otherPlaying || music.isPlaying || scheduler.now() < soundUntil }
            music = Music(context, FakeAudioFocus(), active, scheduler, prepare = MediaPlayer::prepare)
            feedback = DeviceFeedback(Haptics(RecordingView(context)), music, sounds, scheduler::now, speaker)
        }
    }

    @After
    fun release() {
        onMain { feedback.release() }
    }

    @Test
    fun theVoiceIsHeardTogetherWithTheEffect() {
        update(GameStatus.PLAYING)
        send(locked, quad, spawned)
        assertEquals(listOf<GameEvent>(quad), sounds.events)
        assertEquals(quadSaid, speaker.said)
    }

    /** The voice is a choice of its own, so it does not need the effects. */
    @Test
    fun theVoiceSpeaksWithTheEffectsOff() {
        onMain { feedback.apply(GameSettings(sound = false)) }
        update(GameStatus.PLAYING)
        send(locked, quad, spawned)
        assertEquals(quadSaid, speaker.said)
    }

    @Test
    fun nothingIsSaidBeforeTheFirstUpdateNorWhilePaused() {
        send(locked, quad, spawned)
        update(GameStatus.PLAYING)
        update(GameStatus.PAUSED)
        send(locked, quad, spawned)
        assertEquals(emptyList<Callout>(), speaker.said)
    }

    @Test
    fun pausingCutsOffTheVoiceAndForgetsTheCalloutHeldBack() {
        update(GameStatus.PLAYING)
        send(locked, quad)
        val before = speaker.silences
        update(GameStatus.PAUSED)
        assertEquals(before + 1, speaker.silences)

        update(GameStatus.PLAYING)
        send(spawned)
        assertEquals(emptyList<Callout>(), speaker.said)
    }

    @Test
    fun leavingTheForegroundDuringAGameCutsOffTheVoice() {
        update(GameStatus.PLAYING)
        val before = speaker.silences
        update(GameStatus.PLAYING, resumed = false)
        assertEquals(before + 1, speaker.silences)
        send(locked, quad, spawned)
        assertEquals(emptyList<Callout>(), speaker.said)
    }

    @Test
    fun turningSoundOffCutsOffTheVoice() {
        onMain { feedback.apply(GameSettings(sound = false)) }
        assertEquals(1, speaker.silences)
    }

    @Test
    fun theCalloutOfTheWinIsNotCutOffWhenTheScreenTakesInTheNewStatus() {
        update(GameStatus.PLAYING)
        val before = speaker.silences
        send(locked, quad, GameEvent.FullClear, won)
        update(GameStatus.GAME_OVER, resumed = false)
        update(GameStatus.GAME_OVER)
        assertEquals(listOf(Callout(Feat.FULL_CLEAR)), speaker.said)
        assertEquals(before, speaker.silences)
    }

    /** The speaker replaces what it is saying by itself. Only a new callout does that, not just any lock. */
    @Test
    fun aLockWithoutACalloutDoesNotCutOffTheVoice() {
        update(GameStatus.PLAYING)
        val before = speaker.silences
        send(locked, quad, spawned, locked, lines(1), spawned)
        assertEquals(quadSaid, speaker.said)
        assertEquals(before, speaker.silences)
        send(locked, quad, spawned)
        assertEquals(quadSaid + quadSaid, speaker.said)
    }

    @Test
    fun releaseFreesTheSpeakerAndNothingIsSaidAfterwards() {
        update(GameStatus.PLAYING)
        onMain { feedback.release() }
        send(locked, quad, spawned)
        assertEquals(1, speaker.releases)
        assertEquals(emptyList<Callout>(), speaker.said)
    }

    /** "Play again" while the voice still talks about the win: the music is back as soon as that is cut off. */
    @Test
    fun aNewGameCutsOffTheVoiceAndTheMusicDoesNotWaitForItsLength() {
        update(GameStatus.PLAYING)
        pauseMusicLongAgo()
        send(locked, quad, won)
        soundUntil = scheduler.now() + speaker.lengthMs + TAIL_MS
        speaker.onCut = { soundUntil = scheduler.now() + TAIL_MS }
        update(GameStatus.PLAYING, resumed = false)
        update(GameStatus.PLAYING)
        assertFalse(onMain { music.isPlaying })

        onMain { scheduler.advance(TAIL_MS) }
        assertTrue("not back when it was quiet", onMain { music.isPlaying })
    }

    /** No path in the app starts the music without a cut. This is the calculation if one ever does. */
    @Test
    fun aVoiceThatIsNotCutOffDoesNotKeepTheMusicOff() {
        update(GameStatus.PLAYING)
        pauseMusicLongAgo()
        speaker.lengthMs = 1_500L
        send(locked, quad, won)
        val quietIn = speaker.lengthMs + TAIL_MS
        soundUntil = scheduler.now() + quietIn
        update(GameStatus.PLAYING)

        onMain { scheduler.advance(quietIn - 1) }
        assertFalse(onMain { music.isPlaying })
        onMain { scheduler.advance(1) }
        assertTrue("the music stayed off", onMain { music.isPlaying })
    }

    @Test
    fun nothingIsSaidWhileTheMusicWaitsNorAfterwards() {
        update(GameStatus.PLAYING)
        pauseMusicLongAgo()
        send(won)
        soundUntil = scheduler.now() + TAIL_MS
        update(GameStatus.PLAYING)
        send(locked, quad, spawned)
        onMain { scheduler.advance(OWN_TAIL_MS * 2) }
        send(locked, spawned)
        assertEquals(emptyList<Callout>(), speaker.said)

        send(locked, quad, spawned)
        assertEquals(quadSaid, speaker.said)
    }

    /** A callout without words, with Sound off, is no reason for the music to wait. */
    @Test
    fun aCalloutThatIsNotSaidIsNotTakenForOurOwnAudio() {
        onMain { feedback.apply(GameSettings(sound = false)) }
        speaker.lengthMs = 0
        otherPlaying = true
        update(GameStatus.PLAYING)
        send(locked, quad, spawned)
        update(GameStatus.PAUSED)
        update(GameStatus.PLAYING)
        assertEquals(0, scheduler.pendingCount)
    }

    /** Ends the game, so that the music stops, and lets its own tail pass. */
    private fun pauseMusicLongAgo() {
        update(GameStatus.GAME_OVER)
        onMain { scheduler.advance(OWN_TAIL_MS * 2) }
    }

    private fun lines(count: Int) =
        GameEvent.LinesCleared(rows = List(count) { it }, points = 800, combo = 0, backToBack = false)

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
        /** How long after its end a voice still reads as active here. */
        const val TAIL_MS = 300L
    }
}
