package dev.stackfall.feedback

import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.R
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
    private val scheduler = FakeScheduler()
    private val receiverContext = ReceiverContext(context)
    private var otherPlaying = false
    private var ownTailUntil = 0L
    private var checks = 0
    private lateinit var player: MediaPlayer
    private lateinit var music: Music

    @Before
    fun createMusic() {
        music = onMain {
            Music(receiverContext, focus, ::musicActive, scheduler) {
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

        // An update while the loss lasts must not start the track over the other sound.
        play()
        assertFalse(onMain { music.isPlaying })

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
        val broken = onMain { Music(context, focus, { false }) { throw IOException("prepare failed") } }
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

    @Test
    fun anotherAppPlayingAtStartKeepsTheMusicOffWithoutAFocusRequest() {
        otherPlaying = true
        play()
        assertFalse(onMain { music.isPlaying })
        assertEquals(0, focus.requests)
        assertEquals("nothing of ours stopped, so nothing to check again", 0, scheduler.pendingCount)

        otherPlaying = false
        play()
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun anotherAppStartingDuringAGamePauseKeepsTheMusicOff() {
        play()
        pauseGame()
        otherPlaying = true
        play()
        assertFalse(onMain { music.isPlaying })

        onMain { scheduler.advance(OWN_TAIL_MS) }
        assertFalse(onMain { music.isPlaying })
        assertEquals(1, focus.requests)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun ourOwnPauseFollowedAtOnceByResumePlaysAgainFiveTimes() {
        play()
        repeat(5) { round ->
            pauseGame()
            ownTailUntil = scheduler.now() + 300
            play()
            onMain { scheduler.advance(OWN_TAIL_MS) }
            assertTrue("round $round", onMain { music.isPlaying })
        }
    }

    @Test
    fun aGamePausedBeforeTheRecheckStaysSilent() {
        play()
        pauseGame()
        ownTailUntil = scheduler.now() + 300
        play()
        pauseGame()

        onMain { scheduler.advance(OWN_TAIL_MS) }
        assertFalse(onMain { music.isPlaying })
        assertEquals(1, focus.requests)
    }

    @Test
    fun aPermanentLossIsNotTakenForOurOwnTail() {
        play()
        otherPlaying = true
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS) }
        play()
        assertEquals("no recheck is due for another app's sound", 0, scheduler.pendingCount)
        assertEquals(1, focus.requests)
    }

    @Test
    fun aLateFocusGainDoesNotStartOverAnotherApp() {
        play()
        pauseGame()
        otherPlaying = true
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
        play()
        assertFalse(onMain { music.isPlaying })
    }

    @Test
    fun focusHeldThroughATemporaryLossResumesWhateverReadsActive() {
        play()
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }
        otherPlaying = true
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun aDisabledPlayerNeverChecksAndNeverPlays() {
        onMain { music.enabled = false }
        play()
        assertFalse(onMain { music.isPlaying })
        assertEquals(0, checks)
    }

    @Test
    fun unpluggingPausesUntilTheGameIsPausedAndResumed() {
        play()
        assertEquals(1, receiverContext.receivers.size)

        unplug()
        assertFalse(onMain { music.isPlaying })
        assertEquals(1, receiverContext.receivers.size)

        play()
        assertFalse(onMain { music.isPlaying })
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
        assertFalse(onMain { music.isPlaying })

        pauseGame()
        play()
        assertTrue(onMain { music.isPlaying })
        assertEquals(1, receiverContext.receivers.size)
    }

    @Test
    fun unpluggingWhilePausedDoesNothing() {
        play()
        pauseGame()
        assertEquals(0, receiverContext.receivers.size)
        unplug()

        play()
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun anUnplugDuringATemporaryLossKeepsTheMusicOffAfterTheGain() {
        for (loss in TEMPORARY_LOSSES) {
            pauseGame()
            play()
            onMain { music.onFocusChange(loss) }
            assertEquals("loss $loss", 1, receiverContext.receivers.size)

            unplug()
            onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
            assertFalse("loss $loss: started by the focus gain", onMain { music.isPlaying })
            play()
            assertFalse("loss $loss: started by an update", onMain { music.isPlaying })

            pauseGame()
            play()
            assertTrue("loss $loss: not back after pause and resume", onMain { music.isPlaying })
        }
    }

    @Test
    fun anUnplugBeforeATemporaryLossKeepsTheMusicOffAfterTheGain() {
        play()
        unplug()
        for (loss in TEMPORARY_LOSSES) {
            onMain { music.onFocusChange(loss) }
            onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
            assertFalse("loss $loss", onMain { music.isPlaying })
        }
    }

    @Test
    fun anUnplugDuringATemporaryLossIsForgottenAtTheNextStart() {
        val stops = listOf(
            "pause" to { music.update(GameStatus.PAUSED, resumed = true) },
            "game over" to { music.update(GameStatus.GAME_OVER, resumed = true) },
            "new game" to { music.update(GameStatus.READY, resumed = true) },
            "leaving the app" to { music.update(GameStatus.PLAYING, resumed = false) },
            "music off and on" to {
                music.enabled = false
                music.enabled = true
            },
        )
        for ((name, stop) in stops) {
            play()
            onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }
            unplug()

            // The call is still on when the game stops wanting the music.
            onMain { stop() }
            play()
            assertTrue(name, onMain { music.isPlaying })
            assertEquals(name, 1, receiverContext.receivers.size)
            pauseGame()
        }
    }

    @Test
    fun theReceiverStaysRegisteredOnceForAsLongAsTheFocusIsHeld() {
        play()
        play()
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
        assertEquals(1, receiverContext.receivers.size)
        for (loss in TEMPORARY_LOSSES) {
            onMain { music.onFocusChange(loss) }
            onMain { music.onFocusChange(loss) }
            assertEquals("loss $loss", 1, receiverContext.receivers.size)
            onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_GAIN) }
            assertEquals("gain after $loss", 1, receiverContext.receivers.size)
        }
    }

    @Test
    fun theReceiverIsGoneAfterAPermanentLossUntilTheFocusIsGrantedAgain() {
        play()
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS) }
        assertEquals(0, receiverContext.receivers.size)

        play()
        assertEquals(1, receiverContext.receivers.size)

        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }
        onMain { music.onFocusChange(AudioManager.AUDIOFOCUS_LOSS) }
        assertEquals(0, receiverContext.receivers.size)
    }

    @Test
    fun theReceiverIsGoneAfterEveryStop() {
        val stops = listOf(
            "pause" to { music.update(GameStatus.PAUSED, resumed = true) },
            "game over" to { music.update(GameStatus.GAME_OVER, resumed = true) },
            "new game" to { music.update(GameStatus.READY, resumed = true) },
            "leaving the app" to { music.update(GameStatus.PLAYING, resumed = false) },
            "music off" to { music.enabled = false },
        )
        for ((name, stop) in stops) {
            onMain { music.enabled = true }
            play()
            assertEquals(name, 1, receiverContext.receivers.size)
            onMain { stop() }
            assertEquals(name, 0, receiverContext.receivers.size)
        }
    }

    @Test
    fun theReceiverIsGoneAfterAReleaseDuringATemporaryLossAndAfterAPlayerError() {
        fun newMusic() = onMain { Music(receiverContext, focus, { false }, scheduler) { it.prepare() } }
        val released = newMusic()
        onMain {
            released.update(GameStatus.PLAYING, resumed = true)
            released.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            released.release()
            released.release()
        }
        assertEquals(0, receiverContext.receivers.size)

        val failed = newMusic()
        try {
            onMain {
                failed.update(GameStatus.PLAYING, resumed = true)
                failed.onPlayerError(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
            }
            assertEquals(0, receiverContext.receivers.size)
        } finally {
            onMain { failed.release() }
        }
    }

    @Test
    fun aDelayedOrFailedFocusRequestRegistersNothing() {
        for (result in listOf(AudioManager.AUDIOFOCUS_REQUEST_FAILED, AudioManager.AUDIOFOCUS_REQUEST_DELAYED)) {
            focus.result = result
            play()
            assertEquals("result $result", 0, receiverContext.receivers.size)
            pauseGame()
            assertEquals("result $result", 0, receiverContext.receivers.size)
        }
        focus.result = AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        play()
        assertEquals(1, receiverContext.receivers.size)
    }

    @Test
    fun returningToTheAppAfterAnUnplugBringsTheMusicBack() {
        play()
        unplug()
        assertFalse(onMain { music.isPlaying })

        // The app going to the background does not pause the game, only the screen's lifecycle.
        onMain { music.update(GameStatus.PLAYING, resumed = false) }
        play()
        assertTrue(onMain { music.isPlaying })
    }

    @Test
    fun theRecheckWaitsOnlyForTheRestOfTheTail() {
        play()
        pauseGame()
        onMain { scheduler.advance(SINCE_STOP_MS) }
        ownTailUntil = scheduler.now() + 300
        play()

        onMain { scheduler.advance(OWN_TAIL_MS - SINCE_STOP_MS - 1) }
        assertFalse("checked again before the tail was over", onMain { music.isPlaying })
        onMain { scheduler.advance(1) }
        assertTrue("not checked again when the tail was over", onMain { music.isPlaying })
    }

    @Test
    fun aSecondInstanceSharingTheStopTimeWaitsOutTheFirstOnesTail() {
        val ownStop = OwnStop()
        fun newMusic() = onMain {
            Music(receiverContext, focus, ::musicActive, scheduler, ownStop) { it.prepare() }
        }
        val first = newMusic()
        onMain {
            first.update(GameStatus.PLAYING, resumed = true)
            first.release()
        }
        ownTailUntil = scheduler.now() + 300

        val second = newMusic()
        try {
            onMain { second.update(GameStatus.PLAYING, resumed = true) }
            assertFalse(onMain { second.isPlaying })
            onMain { scheduler.advance(OWN_TAIL_MS) }
            assertTrue(onMain { second.isPlaying })
        } finally {
            onMain { second.release() }
        }
    }

    /** The real check is wired: a second real player stands in for another app's audio. */
    @Test
    fun anotherPlayersSoundKeepsTheMusicOffWithTheRealCheck() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        awaitQuiet()
        val other = checkNotNull(MediaPlayer.create(context, R.raw.music_level1))
        var real: Music? = null
        try {
            onMain {
                other.isLooping = true
                other.start()
            }
            awaitOnMain("the other player should read as active") { audioManager.isMusicActive }
            val music = onMain { Music(context) }.also { real = it }

            onMain { music.update(GameStatus.PLAYING, resumed = true) }
            // Long enough for a recheck of an earlier test's stop to have run too.
            Thread.sleep(OWN_TAIL_MS + PLAY_MS)
            assertTrue("the other player stopped", onMain { other.isPlaying })
            assertFalse(onMain { music.isPlaying })
            assertFalse(onMain { music.holdsFocus })
        } finally {
            onMain {
                real?.release()
                other.release()
            }
        }
    }

    /** With the real check: our own track must not count as another app, also right after it stopped. */
    @Test
    fun quickPauseAndResumeBringsTheMusicBackWithTheRealCheck() {
        awaitQuiet()
        val real = onMain { Music(context) }
        try {
            onMain { real.update(GameStatus.PLAYING, resumed = true) }
            awaitOnMain("the music should start") { real.isPlaying }
            repeat(5) { round ->
                Thread.sleep(PLAY_MS)
                onMain {
                    real.update(GameStatus.PAUSED, resumed = true)
                    real.update(GameStatus.PLAYING, resumed = true)
                }
                awaitOnMain("round $round: the music should come back") { real.isPlaying }
            }
        } finally {
            onMain { real.release() }
        }
    }

    /** A new game right after leaving one: the old track's tail must not keep the new one silent. */
    @Test
    fun aNewPlayerRightAfterAReleaseStillPlaysWithTheRealCheck() {
        awaitQuiet()
        val first = onMain { Music(context) }
        onMain { first.update(GameStatus.PLAYING, resumed = true) }
        awaitOnMain("the music should start") { first.isPlaying }
        Thread.sleep(PLAY_MS)
        onMain { first.release() }

        val second = onMain { Music(context) }
        try {
            onMain { second.update(GameStatus.PLAYING, resumed = true) }
            awaitOnMain("the next game's music should start") { second.isPlaying }
        } finally {
            onMain { second.release() }
        }
    }

    /** The focus is really taken from the system, followed when it changes, and given back. */
    @Test
    fun takesFollowsAndGivesBackTheSystemAudioFocus() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val other = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).build()
        awaitQuiet()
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

    /** Stands in for `AudioManager.isMusicActive`: another app, our own track, or its tail. */
    private fun musicActive(): Boolean {
        checks++
        return otherPlaying || music.isPlaying || scheduler.now() < ownTailUntil
    }

    private fun pauseGame() {
        onMain { music.update(GameStatus.PAUSED, resumed = true) }
    }

    private fun unplug() {
        onMain { receiverContext.unplugHeadphones() }
    }

    /** Waits until an earlier test's track no longer reads as active, so the real check starts clean. */
    private fun awaitQuiet() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        awaitOnMain("no music should be active before the test") { !audioManager.isMusicActive }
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
        const val PLAY_MS = 500L
        const val SINCE_STOP_MS = 400L
        val TEMPORARY_LOSSES = listOf(
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
        )
    }
}
