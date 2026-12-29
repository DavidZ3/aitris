package dev.stackfall.feedback

import dev.stackfall.engine.GameEvent

/** A [SoundPlayer] that records the calls and plays nothing. It answers [onEvent] as if a sound started. */
internal class FakeSounds : SoundPlayer {
    override var enabled = true
    val events = mutableListOf<GameEvent>()
    var silences = 0
        private set
    var releases = 0
        private set

    override fun onEvent(event: GameEvent): Boolean {
        events += event
        return enabled
    }

    override fun silence() {
        silences++
    }

    override fun release() {
        releases++
    }
}
