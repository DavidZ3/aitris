package dev.aitris.feedback

/**
 * What [DeviceFeedback] needs of a voice. There is none yet: ADR 0026 says what one has to fulfil and why.
 */
interface Speaker {
    /**
     * Starts to say [callout], on top of the sound effect, and cuts off what is still being said. Returns how long it
     * lasts in milliseconds. When it has no words for [callout], or has not loaded them yet, it changes nothing and
     * returns 0.
     */
    fun say(callout: Callout): Long

    /**
     * Cuts off what is being said, at once. The system may report it as active for no longer than
     * [EFFECT_TAIL_MS] after that, or the music takes it for another app and stays off.
     */
    fun silence()

    /** Cuts off what is being said and frees what this instance holds. Nothing is said afterwards. */
    fun release()
}
