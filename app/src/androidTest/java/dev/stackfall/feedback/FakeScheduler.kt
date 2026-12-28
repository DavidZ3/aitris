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

    fun advance(ms: Long) {
        time += ms
        val due = pending.filterValues { it <= time }.keys.toList()
        due.forEach {
            pending.remove(it)
            it.run()
        }
    }
}
