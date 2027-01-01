package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How many junk rows come in and where their holes are (ENGINE.md section 17, CHEESE). */
class JunkSupplyTest {

    /** The first 14 holes of three seeds, from the table in ENGINE.md section 17. */
    private val goldenHoles = mapOf(
        42L to listOf(5, 1, 3, 7, 6, 3, 2, 5, 0, 9, 5, 3, 0, 3),
        7L to listOf(8, 2, 6, 2, 1, 5, 6, 1, 5, 4, 5, 6, 1, 5),
        0L to listOf(7, 3, 7, 6, 8, 4, 8, 2, 6, 3, 8, 1, 6, 5),
    )

    private fun boardOf(holes: List<Int>): Board = Board.empty().withJunkBelow(holes)

    private fun rowsIn(onBoard: Int, clearedLines: Boolean, goal: Int = 100, cleared: Int = 0): Int =
        JunkSupply(goal, JunkState(cleared, rngState = 1L))
            .refill(boardOf(List(onBoard) { it % 2 }), clearedLines)
            .size

    @Test
    fun theHolesOfASeedAreTheGoldenOnesAlsoAcrossARefill() {
        for ((seed, holes) in goldenHoles) {
            val supply = JunkSupply(100, seed)
            val first = supply.refill(Board.empty(), clearedLines = false)
            // Four of the nine rows are left when the next five come in.
            val second = supply.refill(boardOf(first.takeLast(4)), clearedLines = false)

            assertEquals(holes, first + second, "seed $seed")
        }
    }

    @Test
    fun withoutAClearTheJunkIsFilledUpToNineRows() {
        assertEquals(listOf(9, 5, 1, 0, 0), listOf(0, 4, 8, 9, 10).map { rowsIn(it, clearedLines = false) })
    }

    @Test
    fun afterAClearTheJunkIsFilledUpToFourRowsOnly() {
        assertEquals(listOf(4, 1, 0, 0, 0), listOf(0, 3, 4, 5, 9).map { rowsIn(it, clearedLines = true) })
    }

    @Test
    fun noMoreRowsComeInThanAreLeftOfTheGoal() {
        // Five are left, and the ones on the board are among them.
        assertEquals(listOf(5, 2, 0), listOf(0, 3, 5).map { rowsIn(it, clearedLines = false, cleared = 95) })
        // Three are left.
        assertEquals(listOf(3, 1, 0), listOf(0, 2, 3).map { rowsIn(it, clearedLines = true, cleared = 97) })
        assertEquals(3, rowsIn(onBoard = 0, clearedLines = false, goal = 3))
    }

    @Test
    fun clearedRowsCountDownToZeroAndNotBelow() {
        val supply = JunkSupply(3, seed = 1L)

        val left = List(4) { supply.linesLeft.also { supply.onCleared(1) } } + supply.linesLeft

        assertEquals(listOf(3, 2, 1, 0, 0), left)
    }

    @Test
    fun theHoleBelowARowIsAnyColumnButItsOwn() {
        for (previous in 0 until Board.WIDTH) {
            val supply = JunkSupply(100, JunkState(0, rngState = previous.toLong()))
            val counts = IntArray(Board.WIDTH)
            repeat(9000) { counts[supply.refill(boardOf(List(8) { previous }), clearedLines = false).single()]++ }

            assertEquals(0, counts[previous], "below column $previous")
            // 1000 of each are expected, with a standard deviation of about 30.
            val others = counts.filterIndexed { x, _ -> x != previous }
            assertTrue(others.all { it in 850..1150 }, "below column $previous: ${counts.toList()}")
        }
    }

    @Test
    fun theFirstHoleIsAnyColumn() {
        val counts = IntArray(Board.WIDTH)
        for (seed in 0L until 10_000L) counts[JunkSupply(1, seed).refill(Board.empty(), clearedLines = false).single()]++

        assertTrue(counts.all { it in 850..1150 }, "${counts.toList()}")
    }

    @Test
    fun aSupplyFromASavedStateGoesOnWithTheSameRows() {
        val supply = JunkSupply(50, seed = 9L)
        val board = boardOf(supply.refill(Board.empty(), clearedLines = false).takeLast(2))
        supply.onCleared(7)

        val copy = JunkSupply(50, supply.state())

        assertEquals(supply.state(), copy.state())
        assertEquals(43, copy.linesLeft)
        assertEquals(supply.refill(board, clearedLines = false), copy.refill(board, clearedLines = false))
    }
}
