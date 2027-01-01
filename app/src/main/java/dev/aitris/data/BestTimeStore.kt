package dev.aitris.data

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

private const val MAX_TIMES = 10

/** One game that reached its goal, in [elapsedMs] of play, on the date [epochMillis]. */
interface TimedResult {
    val elapsedMs: Long
    val epochMillis: Long
}

/** One Sprint that reached its goal. */
@Serializable
data class SprintResult(override val elapsedMs: Long, override val epochMillis: Long) : TimedResult

/** One Cheese game that reached its goal, with [pieces] placed. */
@Serializable
data class CheeseResult(
    override val elapsedMs: Long,
    val pieces: Int,
    override val epochMillis: Long,
) : TimedResult

/** The ten best times of one mode. */
interface BestTimeStore<T : TimedResult> {
    /** Stored results, fastest first. */
    val times: Flow<List<T>>

    /** Adds the result if it makes the top 10. Returns its 1-based place, or null. */
    suspend fun submit(result: T): Int?
}

/**
 * [current] (fastest first) with [new] in its place, cut to the ten best, and that 1-based place, or
 * null when [new] does not make the table. Of two equal times the earlier date is first; of two
 * results equal in both, the one that was there.
 */
internal fun <T : TimedResult> insertBestTime(current: List<T>, new: T): Pair<List<T>, Int?> {
    val index = current.indexOfFirst {
        it.elapsedMs > new.elapsedMs || (it.elapsedMs == new.elapsedMs && it.epochMillis > new.epochMillis)
    }.let { if (it < 0) current.size else it }
    if (index >= MAX_TIMES) return current to null
    val updated = current.toMutableList().apply { add(index, new) }.take(MAX_TIMES)
    return updated to index + 1
}
