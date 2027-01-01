package dev.aitris.engine

/**
 * True when the row at height [y] came in as junk. It stays a junk row when a piece fills its hole, so the
 * board alone tells it, also between a lock and its clear and after a restore (ENGINE.md section 17).
 */
internal fun Board.isJunkRow(y: Int): Boolean = (0 until Board.WIDTH).any { x -> get(x, y) == Block.Junk }

/** How many junk rows are on the board. */
internal fun Board.junkRowCount(): Int = (0 until Board.HEIGHT).count { isJunkRow(it) }

/** The column of the hole in the bottom row, or null when that is no junk row. */
internal fun Board.bottomJunkHole(): Int? =
    if (isJunkRow(0)) (0 until Board.WIDTH).firstOrNull { x -> get(x, 0) != Block.Junk } else null

/**
 * A new board with one junk row for each of [holes] pushed in from below, one after another, so the last
 * of them is the bottom row. Everything on the board moves up by as many rows. Rows pushed over the top
 * edge are gone.
 */
internal fun Board.withJunkBelow(holes: List<Int>): Board = Board.fromCells(
    List(Board.WIDTH * Board.HEIGHT) { index ->
        val x = index % Board.WIDTH
        val y = index / Board.WIDTH
        if (y >= holes.size) get(x, y - holes.size) else Block.Junk.takeIf { x != holes[holes.size - 1 - y] }
    },
)
