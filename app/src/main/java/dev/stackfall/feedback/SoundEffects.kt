package dev.stackfall.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import dev.stackfall.R
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameOverReason

/**
 * Plays the game's sound effects through one [SoundPool]. Pass every game event to [onEvent].
 * Sounds play only while [enabled] is true and the sample has finished loading. Call [release]
 * when the game screen leaves.
 */
class SoundEffects(context: Context) : SoundPlayer {

    /** When false, [onEvent] plays nothing. The game screen sets this from the Sound setting. */
    override var enabled: Boolean = true

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    /** Raw resource id to sample id, for the samples that have finished loading. */
    private val loaded = HashMap<Int, Int>()

    /** Sample id to raw resource id, for every sample requested in init. */
    private val rawIdBySample = HashMap<Int, Int>()

    /** The latest streams. More than can play at once, since short sounds may follow a long one. */
    private val streams = ArrayDeque<Int>()

    private var released = false

    /** How many of the samples have finished loading. */
    internal val loadedCount: Int
        get() = loaded.size

    init {
        // The listener must be registered before the first load() call: a sample that finishes
        // loading before the listener exists would never be marked as loaded.
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) rawIdBySample[sampleId]?.let { loaded[it] = sampleId }
        }
        for (rawId in RAW_IDS) {
            rawIdBySample[soundPool.load(context, rawId, 1)] = rawId
        }
    }

    /** Plays the sound for [event] when there is one, [enabled] is true and the sample has loaded. */
    override fun onEvent(event: GameEvent): Boolean {
        if (released) return false
        val sampleId = soundToPlay(event, enabled, loaded) ?: return false
        val streamId = soundPool.play(sampleId, VOLUME, VOLUME, 1, 0, 1f)
        if (streamId == 0) return false
        streams.addLast(streamId)
        if (streams.size > TRACKED_STREAMS) streams.removeFirst()
        return true
    }

    override fun silence() {
        if (released) return
        // Stopping a stream that has already ended does nothing.
        streams.forEach(soundPool::stop)
        streams.clear()
    }

    /** Frees the [SoundPool]. Safe to call twice; [onEvent] plays nothing afterwards. */
    override fun release() {
        if (released) return
        released = true
        soundPool.release()
    }

    private companion object {
        const val MAX_STREAMS = 4
        const val TRACKED_STREAMS = 16

        /**
         * Full volume, the most a SoundPool gives. The files peak at 0.3 of full scale (-10.5 dB). The
         * music at its half volume averages about -14 dB, so most effects are about as loud as it is,
         * and the move and lock ticks are quieter.
         */
        const val VOLUME = 1f

        val RAW_IDS = listOf(
            R.raw.sfx_move,
            R.raw.sfx_rotate,
            R.raw.sfx_lock,
            R.raw.sfx_hold,
            R.raw.sfx_clear,
            R.raw.sfx_clear4,
            R.raw.sfx_levelup,
            R.raw.sfx_gameover,
        )
    }
}

/**
 * The [SoundPool] sample id to play for [event], or null when nothing should play: the effects are
 * [enabled] false, the event is silent, or its sound has not finished loading ([loaded] maps raw
 * resource ids to sample ids).
 */
internal fun soundToPlay(event: GameEvent, enabled: Boolean, loaded: Map<Int, Int>): Int? {
    if (!enabled) return null
    val rawId = soundFor(event) ?: return null
    return loaded[rawId]
}

/** The raw resource id of the sound for [event], or null when the event is silent. */
internal fun soundFor(event: GameEvent): Int? = when (event) {
    GameEvent.Moved -> R.raw.sfx_move
    GameEvent.Rotated -> R.raw.sfx_rotate
    is GameEvent.PieceLocked -> R.raw.sfx_lock
    is GameEvent.Held -> R.raw.sfx_hold
    is GameEvent.LinesCleared -> if (event.rows.size == 4) R.raw.sfx_clear4 else R.raw.sfx_clear
    is GameEvent.LevelUp -> R.raw.sfx_levelup
    // The Sprint goal ends the game as a win, so it does not get the falling sound.
    is GameEvent.GameOver ->
        if (event.reason == GameOverReason.GOAL_REACHED) R.raw.sfx_levelup else R.raw.sfx_gameover
    else -> null
}
