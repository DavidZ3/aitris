package dev.stackfall.data

import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

private const val MS_PER_SECOND = 1000.0

/** The totals over every game that counts (APP.md section 10). [bestScore] leaves Zen out. */
@Serializable
data class LifetimeStats(
    val gamesPlayed: Int = 0,
    val totalScore: Long = 0,
    val bestScore: Long = 0,
    val totalLines: Int = 0,
    val singles: Int = 0,
    val doubles: Int = 0,
    val triples: Int = 0,
    val quads: Int = 0,
    val totalPieces: Int = 0,
    val totalPlayMs: Long = 0,
)

/** These totals with one more game. [final] is its last snapshot, which counts the whole game. */
internal fun LifetimeStats.plus(mode: GameMode, final: GameSnapshot): LifetimeStats = LifetimeStats(
    gamesPlayed = gamesPlayed + 1,
    totalScore = totalScore + final.score,
    // A Zen game cannot end by itself, so it would always win.
    bestScore = if (mode == GameMode.ZEN) bestScore else maxOf(bestScore, final.score),
    totalLines = totalLines + final.lines,
    singles = singles + final.stats.singles,
    doubles = doubles + final.stats.doubles,
    triples = triples + final.stats.triples,
    quads = quads + final.stats.quads,
    totalPieces = totalPieces + final.stats.pieces,
    totalPlayMs = totalPlayMs + final.elapsedMs,
)

/** Pieces locked per second of play, or null before any time has been played. */
internal fun LifetimeStats.piecesPerSecond(): Double? =
    if (totalPlayMs == 0L) null else totalPieces * MS_PER_SECOND / totalPlayMs

/** The lifetime statistics. */
interface StatsStore {
    /** The stored totals. */
    val stats: Flow<LifetimeStats>

    /** Adds one game, with its last snapshot [final]. */
    suspend fun record(mode: GameMode, final: GameSnapshot)
}
