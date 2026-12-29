package dev.stackfall.feedback

import android.view.View
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameStatus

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

/** The [GameFeedback] of a real device: haptics for events, music for the game status and the lifecycle. */
class DeviceFeedback internal constructor(
    private val haptics: Haptics,
    private val music: Music,
) : GameFeedback {

    /** Plays haptics on [view] and music with its application context. */
    constructor(view: View) : this(Haptics(view), Music(view.context.applicationContext))

    override fun onEvent(event: GameEvent) = haptics.onEvent(event)

    override fun update(status: GameStatus, resumed: Boolean) = music.update(status, resumed)

    // The sound setting has no receiver until the sound effects are wired (#39).
    override fun apply(settings: GameSettings) {
        haptics.enabled = settings.haptics
        music.enabled = settings.music
    }

    override fun release() = music.release()
}
