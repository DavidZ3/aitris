package dev.stackfall.data

import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

private const val MAX_DAILY_SCORES = 60

/** The local date of [clock] as an epoch day. */
internal fun epochDay(clock: Clock = Clock.systemDefaultZone()): Long = LocalDate.now(clock).toEpochDay()

/** The best daily game of the day [epochDay]. */
@Serializable
data class DailyScore(val epochDay: Long, val score: Long, val lines: Int, val level: Int)

/** What a submitted daily score means: the [best] of its day now, and whether the score set it. */
data class DailyResult(val best: Long, val isNewBest: Boolean)

/** The best score of each of the sixty most recent days played. */
interface DailyScoreStore {
    /** Stored days, newest first. */
    val scores: Flow<List<DailyScore>>

    /** Keeps [score] if it is the best of its day, and says what it means for that day. */
    suspend fun submit(score: DailyScore): DailyResult
}

/**
 * [current] (newest day first) with [new] as the entry of its day, cut to the sixty most recent
 * days, and what that means. A lower or equal score changes nothing.
 */
internal fun insertDailyScore(current: List<DailyScore>, new: DailyScore): Pair<List<DailyScore>, DailyResult> {
    val held = current.firstOrNull { it.epochDay == new.epochDay }
    if (held != null && new.score <= held.score) return current to DailyResult(held.score, isNewBest = false)
    val updated = (current.filter { it.epochDay != new.epochDay } + new)
        .sortedByDescending { it.epochDay }
        .take(MAX_DAILY_SCORES)
    return updated to DailyResult(new.score, isNewBest = true)
}
