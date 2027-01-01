package dev.aitris.feedback

import android.os.SystemClock
import android.view.View
import dev.aitris.data.GameSettings
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameStatus

/** Everything the game screen makes the player hear and feel. */
interface GameFeedback {
    /** Reacts to one game event. Pass every event, once and in order. */
    fun onEvent(event: GameEvent)

    /** Records the game [status] and whether the screen is [resumed]. Call when either changes. */
    fun update(status: GameStatus, resumed: Boolean)

    /** Takes over the player's [settings]. Call before the first [update] and event, and when they change. */
    fun apply(settings: GameSettings)

    /** Frees what this instance holds. Call when the game screen leaves. */
    fun release()
}

/**
 * The [GameFeedback] of a real device: haptics and sound effects for events, music for the game
 * status and the lifecycle. See APP.md section 9.
 *
 * Effects are heard only while the screen is resumed and the game is not paused, one for each action
 * (see [EffectPicker]), and a new game cuts off what is left of the last one. They never ask
 * for the audio focus. While the music waits to hear whether what is playing is only our own sound, they are
 * held back, so that the wait ends.
 *
 * With a [speaker], a lock can also have a [Callout], said together with the effect and under the same rules
 * (ADR 0026). The app has none yet.
 */
class DeviceFeedback internal constructor(
    private val haptics: Haptics,
    private val music: Music,
    private val sounds: SoundPlayer,
    clock: () -> Long = SystemClock::uptimeMillis,
    private val speaker: Speaker? = null,
) : GameFeedback {

    /** Plays haptics on [view], and music and sound effects with its application context. */
    constructor(view: View) : this(
        Haptics(view),
        Music(view.context.applicationContext),
        SoundEffects(view.context.applicationContext),
    )

    private val picker = EffectPicker(clock)
    private val calloutPicker = CalloutPicker()
    private var audible = false

    override fun onEvent(event: GameEvent) {
        haptics.onEvent(event)
        if (!audible) return
        val heard = picker.pick(event)
        val callout = if (speaker != null) calloutPicker.pick(event) else null
        if (music.awaitsOwnSound) return
        if (heard != null && sounds.onEvent(heard)) music.onOwnEffect(soundLengthMs(heard))
        if (callout != null) say(callout)
    }

    private fun say(callout: Callout) {
        val lengthMs = speaker?.say(callout) ?: return
        if (lengthMs > 0) music.onOwnEffect(lengthMs)
    }

    override fun update(status: GameStatus, resumed: Boolean) {
        audible = resumed && status != GameStatus.PAUSED
        // The screen also reports "not resumed" for a moment on every change of status, so a finished
        // game that is not resumed keeps its game over sound.
        if (status == GameStatus.PAUSED || (!resumed && status == GameStatus.PLAYING)) {
            picker.reset()
            calloutPicker.reset()
            cutOffSounds()
        }
        music.update(status, resumed)
    }

    override fun apply(settings: GameSettings) {
        haptics.enabled = settings.haptics
        sounds.enabled = settings.sound
        if (!settings.sound) cutOffSounds()
        music.enabled = settings.music
    }

    override fun release() {
        audible = false
        sounds.release()
        speaker?.release()
        music.onOwnEffectsCut()
        music.release()
    }

    private fun cutOffSounds() {
        sounds.silence()
        speaker?.silence()
        music.onOwnEffectsCut()
    }
}
