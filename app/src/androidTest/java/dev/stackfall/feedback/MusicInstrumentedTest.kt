package dev.stackfall.feedback

import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.engine.GameStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Checks [Music] with a real MediaPlayer on the device. MediaPlayer calls run on the main thread,
 * as the game screen runs them. Audio focus is a [FakeAudioFocus], except in the one test against
 * the system's AudioManager.
 */
class MusicInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val focus = FakeAudioFocus()
    private lateinit var player: MediaPlayer
    private lateinit var music: Music

    @Before
    fun createMusic() {
        music = onMain {
            Music(context, focus) {
                player = it
                it.prepare()
            }
        }
    }

    @After
    fun releaseMusic() {
        onMain { music.release() }
    }

    @Test
    fun theTrackLoops() {
        assertTrue(onMain { player.isLooping })
    }

    @Test
    fun playingAndResumedStartsPlayback() {
        play()
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun pausedGameStopsPlaybackAndPlayingResumesFromTheSamePosition() {
        // Seek instead of waiting for playback to advance: a loaded emulator may play no audio for seconds.
        val seeked = CountDownLatch(1)
        onMain {
            player.setOnSeekCompleteListener { seeked.countDown() }
            player.seekTo(SEEK_MS, MediaPlayer.SEEK_CLOSEST)
        }
        assertTrue("seek did not complete", seeked.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))

        play()
        onMain { music.update(GameStatus.PAUSED, resumed = true) }
        assertFalse(onMain { music.isPlaying })
        val pausedAt = onMain { music.positionMs }
        assertTrue("paused at $pausedAt ms after a seek to $SEEK_MS ms", pausedAt >= SEEK_MS - LATENCY_TOLERANCE_MS)

        play()
        assertTrue(onMain { music.isPlaying })
        // MediaPlayer reports the position from the audio output, which lags a few tens of
        // milliseconds right after a start. A restart from the beginning would read about 0.
        val resumedAt = onMain { music.positionMs }
        assertTrue(
            "resumed at $resumedAt ms, paused at $pausedAt ms: playback restarted from earlier than the pause",
            resumedAt >= pausedAt - LATENCY_TOLERANCE_MS,
        )
    }

    @Test
    fun focusIsRequestedOnceWhilePlayingAndAbandonedOnPause() {
        play()
        play()
        assertEquals(1, focus.requests)
        assertEquals(0, focus.abandons)

        onMain { music.update(GameStatus.PAUSED, resumed = true) }
        assertEquals(1, focus.abandons)
        assertFalse(onMain { music.holdsFocus })

        play()
        assertEquals(2, focus.requests)
    }

    @Test
    fun releaseAbandonsTheFocus() {
        play()
        onMain { music.release() }
        assertEquals(1, focus.abandons)
    }

    @Test
    fun theTrackIsPausedBeforeTheFocusIsAbandoned() {
        var playingAtAbandon: Boolean? = null
        focus.onAbandon = { playingAtAbandon = music.isPlaying }
        play()
        onMain { music.update(GameStatus.PAUSED, resumed = true) }
        assertEquals(false, playingAtAbandon)
    }

    @Test
    fun deniedFocusStaysSilentAndTheNextUpdateAsksAgain() {
        focus.result = AudioManager.AUDIOFOCUS_REQUEST_FAILED
        play()
        assertFalse(onMain { music.isPlaying })
        assertFalse(onMain { music.holdsFocus })

        focus.result = AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        play()
        assertEquals(2, focus.requests)
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun disablingStopsPlaybackAndEnablingResumesIt() {
        play()

        onMain { music.enabled = false }
        assertFalse(onMain { music.isPlaying })
        assertFalse(onMain { music.holdsFocus })

        play()
        assertFalse(onMain { music.isPlaying })
        assertEquals("a disabled player must not take other apps' focus", 1, focus.requests)

        onMain { music.enabled = true }
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun transientFocusLossPausesAndGainResumesPlayback() {
        play()

        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }
        assertFalse(onMain { music.isPlaying })
        assertEquals("a transient loss keeps the request", 0, focus.abandons)

        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun permanentFocusLossPausesAndAbandonsUntilTheNextUpdate() {
        play()

        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS) }
        assertFalse(onMain { music.isPlaying })
        assertEquals(1, focus.abandons)

        play()
        assertEquals(2, focus.requests)
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun focusGainDoesNotStartPlaybackWhileTheGameIsPaused() {
        play()
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }
        onMain { music.update(GameStatus.PAUSED, resumed = true) }

        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
        assertFalse(onMain { music.isPlaying })
    }

    @Test
    fun notResumedDoesNotPlayEvenWhilePlaying() {
        onMain { music.update(GameStatus.PLAYING, resumed = false) }
        assertFalse(onMain { music.isPlaying })
        assertEquals(0, focus.requests)
    }

    @Test
    fun failedPrepareLeavesASilentInstanceThatTakesNoFocus() {
        val broken = onMain { Music(context, focus) { throw IOException("prepare failed") } }
        onMain { broken.update(GameStatus.PLAYING, resumed = true) }
        assertFalse(onMain { broken.isPlaying })
        assertEquals(0, focus.requests)
        onMain { broken.release() }
    }

    @Test
    fun playerErrorReleasesThePlayerAndTheFocus() {
        play()

        onMain { music.onPlayerError(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0) }
        assertFalse(onMain { music.hasPlayer })
        assertEquals(1, focus.abandons)

        play()
        assertFalse(onMain { music.isPlaying })
    }

    @Test
    fun releaseTwiceAndUpdateAfterReleaseDoNotThrow() {
        play()
        onMain { music.release() }
        onMain { music.release() }
        play()
        assertFalse(onMain { music.isPlaying })
        assertEquals(0, onMain { music.positionMs })
    }

    /** The focus is really taken from the system, followed when it changes, and given back. */
    @Test
    fun takesFollowsAndGivesBackTheSystemAudioFocus() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val other = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).build()
        val real = onMain { Music(context) }
        try {
            onMain { real.update(GameStatus.PLAYING, resumed = true) }
            assertEquals(1, focusEntries())

            assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audioManager.requestAudioFocus(other))
            awaitOnMain("another app taking the focus should pause the music") { !real.isPlaying }
            audioManager.abandonAudioFocusRequest(other)
            awaitOnMain("getting the focus back should resume the music") { real.isPlaying }

            onMain { real.update(GameStatus.PAUSED, resumed = true) }
            assertEquals(0, focusEntries())
        } finally {
            audioManager.abandonAudioFocusRequest(other)
            onMain { real.release() }
        }
    }

    /** How many entries this app has on the system's audio focus stack. */
    private fun focusEntries(): Int {
        val output = instrumentation.uiAutomation.executeShellCommand("dumpsys audio")
        val dump = ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
        return dump.lineSequence().count { "source:" in it && "pack: ${context.packageName} " in it }
    }

    private fun play() {
        onMain { music.update(GameStatus.PLAYING, resumed = true) }
    }

    /** Runs [block] on the main thread and returns its result, rethrowing any failure on the test thread. */
    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /** Polls [condition] on the main thread until [TIMEOUT_MS] has passed, then fails with [message]. */
    private fun awaitOnMain(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!onMain(condition)) {
            check(System.currentTimeMillis() < deadline) { message }
            Thread.sleep(POLL_MS)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val POLL_MS = 20L
        const val SEEK_MS = 1_000L
        const val LATENCY_TOLERANCE_MS = 100
    }
}
