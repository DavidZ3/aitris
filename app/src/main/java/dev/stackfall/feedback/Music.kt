package dev.stackfall.feedback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.stackfall.R
import dev.stackfall.engine.GameStatus
import java.io.IOException

/**
 * Whether the background music plays: the music setting is on, the screen is at least RESUMED,
 * the game is PLAYING and this app holds the audio focus. See APP.md section 9.
 */
internal fun musicShouldPlay(enabled: Boolean, status: GameStatus, resumed: Boolean, hasFocus: Boolean): Boolean =
    enabled && resumed && status == GameStatus.PLAYING && hasFocus

/** The two audio focus calls [Music] makes, so that tests can record them and deny a request. */
internal interface AudioFocus {
    /** As [AudioManager.requestAudioFocus]. */
    fun request(request: AudioFocusRequest): Int

    /** As [AudioManager.abandonAudioFocusRequest]. */
    fun abandon(request: AudioFocusRequest)
}

private class SystemAudioFocus(context: Context) : AudioFocus {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    override fun request(request: AudioFocusRequest): Int = audioManager.requestAudioFocus(request)

    override fun abandon(request: AudioFocusRequest) {
        audioManager.abandonAudioFocusRequest(request)
    }
}

/**
 * How long after our own track stopped the system may still report it as active music. See
 * [ownTailLeftMs].
 */
internal const val OWN_TAIL_MS = 1_000L

/**
 * How long after one of our sound effects ended, or was cut off, the system may still report it as
 * active music: only what is left in the mixer.
 */
internal const val EFFECT_TAIL_MS = 500L

/** How often to look again while a sound effect of ours may still read as active. */
internal const val EFFECT_RECHECK_MS = 50L

/** How much of [tailMs] is left at [now], for a sound of ours that stopped at [stoppedAt]. */
internal fun ownTailLeftMs(stoppedAt: Long?, now: Long, tailMs: Long = OWN_TAIL_MS): Long =
    if (stoppedAt == null) 0 else (stoppedAt + tailMs - now).coerceAtLeast(0)

/** The clock and delayed calls [Music] uses, so that tests can drive time. */
internal interface Scheduler {
    /** A monotonic time in milliseconds. */
    fun now(): Long

    /** Runs [action] on the main thread after [delayMs]. */
    fun postDelayed(action: Runnable, delayMs: Long)

    /** Drops a pending [action]. */
    fun cancel(action: Runnable)
}

private object MainThreadScheduler : Scheduler {
    private val handler = Handler(Looper.getMainLooper())

    override fun now(): Long = SystemClock.uptimeMillis()

    override fun postDelayed(action: Runnable, delayMs: Long) {
        handler.postDelayed(action, delayMs)
    }

    override fun cancel(action: Runnable) {
        handler.removeCallbacks(action)
    }
}

/**
 * When our own audio was last heard: when a track of ours last stopped, and when the latest sound
 * effect ends, both forgotten when the focus is lost for good. The game screen shares one across its
 * [Music] instances, so that leaving a game and starting the next one at once does not mistake the
 * old sounds for another app.
 */
internal class OwnStop {
    var at: Long? = null
    var effectsEndAt: Long? = null
}

private val processOwnStop = OwnStop()

/**
 * Plays the level 1 track on a looping [MediaPlayer], and only while this app holds the audio focus.
 * It never takes the focus while another app is playing. It pauses when headphones are unplugged, and
 * listens for that for as long as it holds the focus request, also while a temporary loss has it paused.
 * Call [update] whenever the game phase or the screen's lifecycle changes, and [release] when the
 * game screen leaves.
 *
 * Music is never worth a crash: if the player cannot be prepared, or fails later, this instance
 * stays silent and takes no audio focus.
 */
class Music internal constructor(
    private val context: Context,
    private val audioFocus: AudioFocus,
    private val otherAudioActive: () -> Boolean,
    private val scheduler: Scheduler = MainThreadScheduler,
    private val ownStop: OwnStop = OwnStop(),
    prepare: (MediaPlayer) -> Unit,
) {

    constructor(context: Context) : this(
        context = context,
        audioFocus = SystemAudioFocus(context),
        otherAudioActive = context.getSystemService(AudioManager::class.java)::isMusicActive,
        ownStop = processOwnStop,
        prepare = MediaPlayer::prepare,
    )

    /** The music setting. Turning it off pauses the track at once; turning it on resumes it if the game is playing. */
    var enabled: Boolean = true
        set(value) {
            field = value
            refresh()
        }

    private var phase = GameStatus.READY
    private var resumed = false
    private var hasFocus = false
    private var focusRequested = false

    /** True while a check is due for when our own sound is over. */
    internal var awaitsOwnSound = false
        private set

    /** Set when the headphones are unplugged, until the game would start the music anew. */
    private var unplugged = false

    private val recheck = Runnable { refresh() }
    private val unplugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            unplugged = true
            pauseIfPlaying()
        }
    }

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(MUSIC_ATTRIBUTES)
        .setOnAudioFocusChangeListener { onFocusChange(it) }
        .build()
    private var player: MediaPlayer? = createPlayer(context, prepare)

    /** True while the track is playing. */
    internal val isPlaying: Boolean
        get() = player?.isPlaying == true

    /** True while this instance holds an audio focus request. */
    internal val holdsFocus: Boolean
        get() = focusRequested

    /** True while there is a player: it was prepared, has not failed and is not released. */
    internal val hasPlayer: Boolean
        get() = player != null

    /** Playback position in milliseconds, or 0 after [release]. */
    internal val positionMs: Int
        get() = player?.currentPosition ?: 0

    /** Records that a sound effect of ours, [lengthMs] long, starts now. */
    internal fun onOwnEffect(lengthMs: Long) {
        val end = scheduler.now() + lengthMs
        ownStop.effectsEndAt = maxOf(end, ownStop.effectsEndAt ?: end)
    }

    /** Records that the sound effects still playing were just cut off. */
    internal fun onOwnEffectsCut() {
        val now = scheduler.now()
        ownStop.effectsEndAt = ownStop.effectsEndAt?.let { minOf(it, now) }
    }

    /** Records the current [phase] and whether the screen is [resumed], then starts or pauses the track. */
    fun update(phase: GameStatus, resumed: Boolean) {
        this.phase = phase
        this.resumed = resumed
        refresh()
    }

    /**
     * Reacts to an audio focus change. Gaining the focus resumes the track if it should play. Losing
     * it pauses the track; a permanent loss also gives the focus up, so the next [update] asks again.
     */
    internal fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                // A callback can still be queued after we gave the focus up.
                if (!focusRequested) return
                hasFocus = true
                refresh()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                pauseIfPlaying()
                // Another app has taken over, so whatever plays now is not our own sound.
                ownStop.at = null
                ownStop.effectsEndAt = null
                releaseFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                hasFocus = false
                pauseIfPlaying()
            }
        }
    }

    /** Reacts to a playback error (the player is unusable after one) by giving up the player and the focus. */
    internal fun onPlayerError(what: Int, extra: Int) {
        Log.w(TAG, "Music player failed: what=$what extra=$extra")
        release()
    }

    /** Frees the [MediaPlayer] and gives up the audio focus. Safe to call twice; [update] does nothing afterwards. */
    fun release() {
        cancelRecheck()
        pauseIfPlaying()
        player?.release()
        player = null
        releaseFocus()
    }

    private fun refresh() {
        val current = player ?: return
        val wanted = enabled && resumed && phase == GameStatus.PLAYING
        cancelRecheck()
        if (!wanted) unplugged = false
        if (wanted && !unplugged) requestFocus()
        if (!unplugged && musicShouldPlay(enabled, phase, resumed, hasFocus)) {
            if (!current.isPlaying) current.start()
        } else {
            pauseIfPlaying()
        }
        // Only after the pause: another app may resume as soon as the focus is given up.
        if (!wanted) releaseFocus()
    }

    private fun cancelRecheck() {
        scheduler.cancel(recheck)
        awaitsOwnSound = false
    }

    private fun pauseIfPlaying() {
        val current = player ?: return
        if (!current.isPlaying) return
        current.pause()
        ownStop.at = scheduler.now()
    }

    /**
     * Asks for the focus, unless another app is playing. Our own track and sound effects can read as
     * active for a moment after they stopped; then see [awaitOwnSound].
     */
    private fun requestFocus() {
        if (focusRequested) return
        if (otherAudioActive()) {
            awaitOwnSound()
            return
        }
        hasFocus = audioFocus.request(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusRequested = hasFocus
        if (hasFocus) context.registerReceiver(unplugReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    /**
     * Plans the next check if what reads as active may be our own. After our track alone, that is one
     * check when its tail is over. While a sound effect's tail runs, it is one every
     * [EFFECT_RECHECK_MS], so that the music starts as soon as the system reports quiet.
     */
    private fun awaitOwnSound() {
        val now = scheduler.now()
        val effectTail = ownTailLeftMs(ownStop.effectsEndAt, now, EFFECT_TAIL_MS)
        val tail = maxOf(ownTailLeftMs(ownStop.at, now), effectTail)
        if (tail <= 0) return
        scheduler.postDelayed(recheck, if (effectTail > 0) minOf(tail, EFFECT_RECHECK_MS) else tail)
        awaitsOwnSound = true
    }

    private fun releaseFocus() {
        if (!focusRequested) return
        context.unregisterReceiver(unplugReceiver)
        audioFocus.abandon(focusRequest)
        focusRequested = false
        hasFocus = false
    }

    private fun createPlayer(context: Context, prepare: (MediaPlayer) -> Unit): MediaPlayer? {
        val created = MediaPlayer()
        return try {
            created.setAudioAttributes(MUSIC_ATTRIBUTES)
            context.resources.openRawResourceFd(R.raw.music_level1).use { fd ->
                created.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            prepare(created)
            created.isLooping = true
            created.setVolume(VOLUME, VOLUME)
            created.setOnErrorListener { _, what, extra ->
                onPlayerError(what, extra)
                true
            }
            created
        } catch (e: IOException) {
            discard(created, e)
        } catch (e: RuntimeException) {
            discard(created, e)
        }
    }

    private fun discard(failed: MediaPlayer, cause: Exception): MediaPlayer? {
        Log.w(TAG, "Music player could not be prepared", cause)
        failed.release()
        return null
    }

    private companion object {
        const val TAG = "Music"
        const val VOLUME = 0.5f

        val MUSIC_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}
