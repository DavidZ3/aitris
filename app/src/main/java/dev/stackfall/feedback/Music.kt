package dev.stackfall.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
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
 * Plays the level 1 track on a looping [MediaPlayer], and only while this app holds the audio focus
 * (so the owner's podcasts or music apps are not played over). Call [update] whenever the game phase
 * or the screen's lifecycle changes, and [release] when the game screen leaves.
 *
 * Music is never worth a crash: if the player cannot be prepared, or fails later, this instance
 * stays silent and takes no audio focus.
 */
class Music internal constructor(
    context: Context,
    private val audioFocus: AudioFocus,
    prepare: (MediaPlayer) -> Unit,
) {

    constructor(context: Context) : this(context, SystemAudioFocus(context), MediaPlayer::prepare)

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
                hasFocus = true
                refresh()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                pauseIfPlaying()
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
        player?.release()
        player = null
        releaseFocus()
    }

    private fun refresh() {
        val current = player ?: return
        val wanted = enabled && resumed && phase == GameStatus.PLAYING
        if (wanted) requestFocus()
        if (musicShouldPlay(enabled, phase, resumed, hasFocus)) {
            if (!current.isPlaying) current.start()
        } else {
            pauseIfPlaying()
        }
        // Only after the pause: another app may resume as soon as the focus is given up.
        if (!wanted) releaseFocus()
    }

    private fun pauseIfPlaying() {
        val current = player ?: return
        if (current.isPlaying) current.pause()
    }

    private fun requestFocus() {
        if (focusRequested) return
        hasFocus = audioFocus.request(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusRequested = hasFocus
    }

    private fun releaseFocus() {
        if (!focusRequested) return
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
