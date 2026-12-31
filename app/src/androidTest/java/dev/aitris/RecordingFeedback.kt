package dev.stackfall

import dev.stackfall.data.GameSettings
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameStatus
import dev.stackfall.feedback.GameFeedback

/** One call of the game screen to its [GameFeedback]. */
internal sealed interface FeedbackCall {
    data class Apply(val settings: GameSettings) : FeedbackCall
    data class Update(val status: GameStatus, val resumed: Boolean) : FeedbackCall
    data class Event(val event: GameEvent) : FeedbackCall
    data object Release : FeedbackCall
}

/** Records every call of the game screen in order, and does nothing else. Read it on the main thread. */
internal class RecordingFeedback : GameFeedback {
    val calls = mutableListOf<FeedbackCall>()
    val applied: List<GameSettings> get() = calls.filterIsInstance<FeedbackCall.Apply>().map { it.settings }
    val updates: List<Pair<GameStatus, Boolean>>
        get() = calls.filterIsInstance<FeedbackCall.Update>().map { it.status to it.resumed }
    val events: List<GameEvent> get() = calls.filterIsInstance<FeedbackCall.Event>().map { it.event }
    val releases: Int get() = calls.count { it == FeedbackCall.Release }

    override fun apply(settings: GameSettings) {
        calls += FeedbackCall.Apply(settings)
    }

    override fun update(status: GameStatus, resumed: Boolean) {
        calls += FeedbackCall.Update(status, resumed)
    }

    override fun onEvent(event: GameEvent) {
        calls += FeedbackCall.Event(event)
    }

    override fun release() {
        calls += FeedbackCall.Release
    }
}
