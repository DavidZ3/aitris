package dev.stackfall.data

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

private const val MAX_SPRINT_TIMES = 10

/** One Sprint that reached its goal. */
@Serializable
data class SprintResult(val elapsedMs: Long, val epochMillis: Long)

/** The ten best Sprint times. */
interface SprintTimeStore {
    /** Stored results, fastest first. */
    val times: Flow<List<SprintResult>>

    /** Adds the result if it makes the top 10. Returns its 1-based place, or null. */
    suspend fun submit(result: SprintResult): Int?
}

/**
 * [current] (fastest first) with [new] in its place, cut to the ten best, and that 1-based place, or
 * null when [new] does not make the table. Of two equal times the earlier date is first; of two equal
 * results, the one that was there.
 */
internal fun insertSprintResult(current: List<SprintResult>, new: SprintResult): Pair<List<SprintResult>, Int?> {
    val index = current.indexOfFirst {
        it.elapsedMs > new.elapsedMs || (it.elapsedMs == new.elapsedMs && it.epochMillis > new.epochMillis)
    }.let { if (it < 0) current.size else it }
    if (index >= MAX_SPRINT_TIMES) return current to null
    val updated = current.toMutableList().apply { add(index, new) }.take(MAX_SPRINT_TIMES)
    return updated to index + 1
}
