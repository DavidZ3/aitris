package dev.stackfall.feedback

import android.media.AudioManager
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.engine.Cell
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.PieceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Checks the real [SoundEffects] on the device: its samples, its release and what the system makes of it. */
@RunWith(AndroidJUnit4::class)
class SoundEffectsInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val events = listOf(
        GameEvent.Moved,
        GameEvent.Rotated,
        GameEvent.PieceLocked(PieceType.I, listOf(Cell(0, 0))),
        GameEvent.Held(PieceType.I),
        GameEvent.LinesCleared(rows = listOf(0), points = 100, combo = 0, backToBack = false),
        GameEvent.LinesCleared(rows = listOf(0, 1, 2, 3), points = 800, combo = 0, backToBack = false),
        GameEvent.LevelUp(level = 2),
        GameEvent.GameOver(GameOverReason.LOCK_OUT),
    )

    @Test
    fun allSamplesLoadAndPlayAndReleaseIsSafe() {
        val sounds = loadedSounds()
        try {
            for (event in events) assertTrue("$event did not play", onMain { sounds.onEvent(event) })
            onMain { sounds.silence() }
        } finally {
            onMain { sounds.release() }
        }
        onMain {
            sounds.release()
            sounds.silence()
        }
        assertFalse(onMain { sounds.onEvent(GameEvent.Moved) })
    }

    @Test
    fun releasingBeforeTheSamplesHaveLoadedIsSafe() {
        onMain {
            val sounds = SoundEffects(context)
            assertFalse(sounds.onEvent(GameEvent.Moved))
            sounds.release()
        }
    }

    @Test
    fun playingAnEffectTakesNoAudioFocus() {
        val before = focusEntries()
        val sounds = loadedSounds()
        try {
            onMain { sounds.onEvent(events.last()) }
            assertEquals(before, focusEntries())
        } finally {
            onMain { sounds.release() }
        }
    }

    /** With the real check: the system counts our effects as music, and the next game's music must still start. */
    @Test
    fun aGameOverSoundRightBeforeARestartDoesNotKeepTheMusicOffWithTheRealCheck() {
        await("no music should be active before the test") { !audioManager.isMusicActive }
        val sounds = loadedSounds()
        val music = onMain {
            Music(context, FakeAudioFocus(), audioManager::isMusicActive, prepare = MediaPlayer::prepare)
        }
        val feedback = onMain { DeviceFeedback(Haptics(RecordingView(context)), music, sounds) }
        try {
            onMain {
                feedback.update(GameStatus.GAME_OVER, resumed = true)
                feedback.onEvent(events.last())
            }
            await("the effect should read as active, or this test tests nothing") { audioManager.isMusicActive }
            onMain { feedback.update(GameStatus.PLAYING, resumed = true) }
            await("the music should start") { music.isPlaying }
        } finally {
            onMain { feedback.release() }
        }
    }

    /** The game over sound lasts 700 ms, so a system that is quiet well before that shows it was cut. */
    @Test
    fun silenceCutsASoundShort() {
        await("no music should be active before the test") { !audioManager.isMusicActive }
        val sounds = loadedSounds()
        try {
            onMain { sounds.onEvent(events.last()) }
            await("the effect should read as active") { audioManager.isMusicActive }
            onMain { sounds.silence() }
            await("the effect played on", EFFECT_TAIL_MS) { !audioManager.isMusicActive }
        } finally {
            onMain { sounds.release() }
        }
    }

    private fun loadedSounds(): SoundEffects {
        val sounds = onMain { SoundEffects(context) }
        await("all samples should load", LOAD_TIMEOUT_MS) { sounds.loadedCount == SAMPLES }
        return sounds
    }

    /** How many entries this app has on the system's audio focus stack. */
    private fun focusEntries(): Int {
        val output = instrumentation.uiAutomation.executeShellCommand("dumpsys audio")
        val dump = ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
        return dump.lineSequence().count { "source:" in it && "pack: ${context.packageName} " in it }
    }

    private fun await(message: String, timeoutMs: Long = TIMEOUT_MS, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!onMain(condition)) {
            check(System.currentTimeMillis() < deadline) { message }
            Thread.sleep(POLL_MS)
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private companion object {
        const val SAMPLES = 8
        const val LOAD_TIMEOUT_MS = 10_000L
        const val TIMEOUT_MS = 30_000L
        const val POLL_MS = 10L
    }
}
