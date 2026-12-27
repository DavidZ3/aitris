package dev.stackfall.feedback

import android.media.AudioFocusRequest
import android.media.AudioManager

/** An [AudioFocus] that records the calls and answers [result], without touching the system. */
internal class FakeAudioFocus : AudioFocus {
    var result = AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    var requests = 0
        private set
    var abandons = 0
        private set

    /** Runs inside [abandon], to look at the player at that moment. */
    var onAbandon: () -> Unit = {}

    override fun request(request: AudioFocusRequest): Int {
        requests++
        return result
    }

    override fun abandon(request: AudioFocusRequest) {
        abandons++
        onAbandon()
    }
}
