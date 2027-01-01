package dev.aitris.engine

/**
 * The junk of one [GameMode.CHEESE] game: counts the cleared junk rows toward [goal] and decides how many
 * rows come in and where their holes are (ENGINE.md section 17). The holes have a generator of their own, so
 * the junk does not change the piece order of a seed.
 */
internal class JunkSupply private constructor(private val goal: Int, cleared: Int, private val rng: Rng) {

    /** The junk of a new game with [seed], the seed of the whole game. */
    constructor(goal: Int, seed: Long) : this(goal, 0, Rng(seed xor SEED_MASK))

    /** The junk of a saved game. */
    constructor(goal: Int, state: JunkState) : this(goal, state.cleared, Rng(state.rngState))

    private var cleared = cleared

    /** Junk rows still to clear, on the board or to come; never below 0. */
    val linesLeft: Int
        get() = (goal - cleared).coerceAtLeast(0)

    /** What has to be saved to go on with the same rows. */
    fun state(): JunkState = JunkState(cleared, rng.state)

    /** Counts [rows] cleared junk rows. */
    fun onCleared(rows: Int) {
        cleared += rows
    }

    /**
     * The holes of the rows that come in below [board] after a lock that cleared lines or not
     * ([clearedLines]), in the order they come in. Empty when the board has enough junk, or all that is left.
     */
    fun refill(board: Board, clearedLines: Boolean): List<Int> {
        val kept = if (clearedLines) ROWS_AFTER_A_CLEAR else ROWS
        val missing = minOf(kept, linesLeft) - board.junkRowCount()
        var previous = board.bottomJunkHole()
        return List(missing.coerceAtLeast(0)) { nextHole(previous).also { previous = it } }
    }

    /** A random column other than [previous], each as likely. Takes one number from the generator. */
    private fun nextHole(previous: Int?): Int {
        if (previous == null) return rng.nextInt(Board.WIDTH)
        val column = rng.nextInt(Board.WIDTH - 1)
        return if (column < previous) column else column + 1
    }

    private companion object {
        /** Junk rows on the board at the start and after a lock that cleared nothing. */
        const val ROWS = 9

        /** Junk rows on the board at least after a lock that cleared a line. */
        const val ROWS_AFTER_A_CLEAR = 4

        /** Sets the holes apart from the pieces, which use the seed as it is. */
        const val SEED_MASK = 0x6A756E6B20726F77L
    }
}
