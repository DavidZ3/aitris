package dev.aitris.feedback

/** A [Speaker] that records the calls and says nothing. Each callout counts as [lengthMs] long. */
internal class FakeSpeaker : Speaker {
    var lengthMs = 1_000L
    val said = mutableListOf<Callout>()
    var silences = 0
        private set
    var releases = 0
        private set

    /** Runs inside [silence] and [release], to move what a test's "music active" check reports. */
    var onCut: () -> Unit = {}

    override fun say(callout: Callout): Long {
        said += callout
        return lengthMs
    }

    override fun silence() {
        silences++
        onCut()
    }

    override fun release() {
        releases++
        onCut()
    }
}
