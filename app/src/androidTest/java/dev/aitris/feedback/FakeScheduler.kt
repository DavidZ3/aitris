package dev.stackfall.feedback

/** A [Scheduler] whose time only moves when [advance] is called. Delayed actions run inside it. */
internal class FakeScheduler : Scheduler {
    private var time = 10_000L
    private val pending = mutableMapOf<Runnable, Long>()

    val pendingCount: Int
        get() = pending.size

    override fun now(): Long = time

    override fun postDelayed(action: Runnable, delayMs: Long) {
        pending[action] = time + delayMs
    }

    override fun cancel(action: Runnable) {
        pending.remove(action)
    }

    /** Moves time on, running each action at the time it is due, also one that an action posts. */
    fun advance(ms: Long) {
        val end = time + ms
        while (true) {
            val next = pending.entries.filter { it.value <= end }.minByOrNull { it.value } ?: break
            val action = next.key
            time = next.value
            pending.remove(action)
            action.run()
        }
        time = end
    }
}
