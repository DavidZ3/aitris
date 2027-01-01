package dev.aitris.game

import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi

/**
 * Counts how often the body of a composable runs. The Compose compiler reports every run that is not
 * skipped, with the name of the function and its place in the source.
 */
@OptIn(InternalComposeTracingApi::class)
internal class RunCounter : CompositionTracer {
    private val counts = mutableMapOf<String, Int>()

    @Synchronized
    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
        val name = info.substringBefore(" (")
        counts[name] = (counts[name] ?: 0) + 1
    }

    override fun traceEventEnd() = Unit

    override fun isTraceInProgress(): Boolean = true

    @Synchronized
    fun of(name: String): Int = counts[name] ?: 0

    /** Every composable of the app that has run, with how often. */
    @Synchronized
    fun ofTheApp(): Map<String, Int> = counts.filterKeys { it.startsWith("dev.aitris.") }

    @Synchronized
    fun clear() = counts.clear()
}

/** Takes the place of a [RunCounter] once a test is over: a tracer cannot be removed. */
@OptIn(InternalComposeTracingApi::class)
internal object NoTracer : CompositionTracer {
    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit

    override fun traceEventEnd() = Unit

    override fun isTraceInProgress(): Boolean = false
}
