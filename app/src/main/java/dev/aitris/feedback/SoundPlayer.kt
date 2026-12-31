package dev.stackfall.feedback

import dev.stackfall.engine.GameEvent

/** What [DeviceFeedback] needs of the sound effects, so that tests can record the calls. [SoundEffects] is the real one. */
interface SoundPlayer {
    /** The Sound setting. While false, [onEvent] plays nothing. */
    var enabled: Boolean

    /** Plays the sound for [event] and returns whether one started. */
    fun onEvent(event: GameEvent): Boolean

    /** Cuts off the sounds that are still playing. */
    fun silence()

    /** Frees what this instance holds. Nothing plays afterwards. */
    fun release()
}
