package dev.aitris.engine

/**
 * The result of a single piece lock.
 *
 * @property points points awarded for this lock, including combo, back-to-back and full clear bonuses
 * @property linesCleared number of lines cleared by this lock (0..4)
 * @property combo combo counter after this lock; -1 when no lines were cleared
 * @property backToBack true when this lock was a back-to-back quad or line-clearing T-spin
 * @property levelUp true when this lock raised the level
 */
data class LockScore(
    val points: Int,
    val linesCleared: Int,
    val combo: Int,
    val backToBack: Boolean,
    val levelUp: Boolean,
)

/**
 * Tracks score, lines, level, combo and back-to-back state for one game.
 *
 * Rules are defined in docs/ENGINE.md sections 12 and 16.
 *
 * @property startLevel the level the game starts at
 * @property levelLocked true keeps the level at [startLevel] however many lines are cleared (Sprint, Zen)
 */
class Scoring(val startLevel: Int = 1, val levelLocked: Boolean = false) {

    /** Total score so far. */
    var score: Long = 0
        private set

    /** Total lines cleared so far. */
    var lines: Int = 0
        private set

    /** Current level, derived from [startLevel] and [lines]; stays [startLevel] when [levelLocked]. */
    var level: Int = startLevel
        private set

    /** Current combo counter; -1 when the last lock cleared no lines. */
    var combo: Int = -1
        private set

    /** True when the next quad or line-clearing T-spin would be back-to-back. */
    var backToBackActive: Boolean = false
        private set

    /** Ends the combo without a lock. Back-to-back is kept. Used when a Zen game clears its board. */
    internal fun endCombo() {
        combo = -1
    }

    /** Records one row of soft drop. */
    fun onSoftDropRow() {
        score += 1
    }

    /** Records a hard drop that moved the piece down [rows] rows. */
    fun onHardDrop(rows: Int) {
        score += 2L * rows
    }

    /**
     * Scores a piece lock that cleared [linesCleared] lines, as a [tSpin] when it is not NONE
     * (ENGINE.md sections 12 and 16). A T-spin line count above its table (FULL above 3, MINI
     * above 2) is scored as the largest line count in the table; a T cannot clear that many.
     * [fullClear] says that the clear left the board empty, which adds a bonus by the number of lines. The bonus
     * does not touch the combo or the back-to-back chain.
     *
     * @throws IllegalArgumentException if [linesCleared] is outside 0..4.
     */
    fun onLock(linesCleared: Int, tSpin: TSpinKind = TSpinKind.NONE, fullClear: Boolean = false): LockScore {
        require(linesCleared in 0..4) { "linesCleared must be in 0..4, was $linesCleared" }
        val levelBefore = level
        if (linesCleared == 0) {
            combo = -1
            val points = baseFor(0, tSpin) * levelBefore
            score += points
            return LockScore(points, 0, -1, false, false)
        }
        val chainLock = linesCleared == 4 || tSpin != TSpinKind.NONE
        var base = baseFor(linesCleared, tSpin) * levelBefore
        val backToBack = chainLock && backToBackActive
        if (backToBack) base = base * 3 / 2
        backToBackActive = chainLock
        combo += 1
        val comboPoints = if (combo >= 1) COMBO_POINTS * combo * levelBefore else 0
        val fullClearPoints = if (fullClear) fullClearBonus(linesCleared, backToBack) * levelBefore else 0
        val points = base + comboPoints + fullClearPoints
        score += points
        lines += linesCleared
        if (!levelLocked) level = startLevel + lines / LINES_PER_LEVEL
        return LockScore(points, linesCleared, combo, backToBack, level > levelBefore)
    }

    /** A T-spin counts by its lines here, and back-to-back changes the bonus of four lines only. */
    private fun fullClearBonus(linesCleared: Int, backToBack: Boolean): Int =
        if (linesCleared == 4 && backToBack) BACK_TO_BACK_QUAD_FULL_CLEAR_POINTS else FULL_CLEAR_POINTS[linesCleared]

    private fun baseFor(linesCleared: Int, tSpin: TSpinKind): Int = when (tSpin) {
        TSpinKind.NONE -> BASE_POINTS[linesCleared]
        TSpinKind.FULL -> FULL_T_SPIN_POINTS[minOf(linesCleared, FULL_T_SPIN_POINTS.lastIndex)]
        TSpinKind.MINI -> MINI_T_SPIN_POINTS[minOf(linesCleared, MINI_T_SPIN_POINTS.lastIndex)]
    }

    /**
     * Restores the saved counters and combo state. Used by [Game.restore].
     * The caller is trusted: values are not validated.
     */
    internal fun restore(
        score: Long,
        lines: Int,
        level: Int,
        combo: Int,
        backToBackActive: Boolean,
    ) {
        this.score = score
        this.lines = lines
        this.level = level
        this.combo = combo
        this.backToBackActive = backToBackActive
    }

    private companion object {
        val BASE_POINTS = intArrayOf(0, 100, 300, 500, 800)
        val FULL_T_SPIN_POINTS = intArrayOf(400, 800, 1200, 1600)
        val MINI_T_SPIN_POINTS = intArrayOf(100, 200, 400)
        val FULL_CLEAR_POINTS = intArrayOf(0, 800, 1200, 1800, 2000)
        const val BACK_TO_BACK_QUAD_FULL_CLEAR_POINTS = 3200
        const val COMBO_POINTS = 50
        const val LINES_PER_LEVEL = 10
    }
}
