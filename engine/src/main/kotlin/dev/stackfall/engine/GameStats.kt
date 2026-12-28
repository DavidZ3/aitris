package dev.stackfall.engine

/**
 * What the player has done so far in one game (ENGINE.md section 14). No rule reads it.
 *
 * @property pieces pieces locked, including one whose lock ended the game. Holding a piece does not count.
 * @property singles locks that cleared one line. Like the other clear counters, a clear is counted
 *   exactly when its rows are added to the line count.
 * @property doubles locks that cleared two lines.
 * @property triples locks that cleared three lines.
 * @property quads locks that cleared four lines.
 */
data class GameStats(
    val pieces: Int = 0,
    val singles: Int = 0,
    val doubles: Int = 0,
    val triples: Int = 0,
    val quads: Int = 0,
) {
    /** These stats with one clear of [rows] lines added; a lock that cleared nothing changes nothing. */
    internal fun withClear(rows: Int): GameStats = when (rows) {
        1 -> copy(singles = singles + 1)
        2 -> copy(doubles = doubles + 1)
        3 -> copy(triples = triples + 1)
        4 -> copy(quads = quads + 1)
        else -> this
    }
}
