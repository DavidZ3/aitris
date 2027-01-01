package dev.aitris.game

import dev.aitris.engine.Board

/**
 * A line-clear flash to draw over the well. [rows] are the board `y` values the game reported in
 * `GameEvent.LinesCleared`, which are the positions before the clear. [quad] is true for a four-line
 * clear, which also outlines the well. The age of the flash is kept by whoever draws it.
 *
 * Not a data class on purpose: two clears of the same rows are two flashes, and each one restarts
 * the fade.
 */
class LineFlash(val rows: List<Int>, val quad: Boolean)

/** How long a line-clear flash stays visible, in milliseconds. */
internal const val FLASH_MS = 250f

/** Nanoseconds in one millisecond, for converting frame-clock times to the milliseconds [flashAlpha] takes. */
internal const val NANOS_PER_MS = 1_000_000f

/** Number of rows a single clear must remove to count as a quad (four-line clear). */
internal const val QUAD_ROW_COUNT = 4

/**
 * Opacity of the flash [elapsedMs] after it started: 0.6 at the start, fading linearly to 0 at
 * [FLASH_MS]. Zero before the start and at or after the end.
 */
internal fun flashAlpha(elapsedMs: Float): Float =
    if (elapsedMs < 0f || elapsedMs >= FLASH_MS) 0f else 0.6f * (1f - elapsedMs / FLASH_MS)

/** One flashed row to draw: its top edge in pixels, its height, and the alpha of the white fill. */
data class FlashRect(val top: Float, val height: Float, val alpha: Float)

/**
 * The rectangles to draw for [flash] when it is [ageMs] old, with [cell] pixels per block. Empty when
 * there is no flash or it has faded out. [rows] is how many rows the well shows: rows at `y >= rows` are
 * hidden and skipped, and row `y` is drawn at screen row `rows - 1 - y`, as in APP.md section 4.
 */
internal fun flashRows(
    flash: LineFlash?,
    ageMs: Float,
    cell: Float,
    rows: Int = Board.VISIBLE_HEIGHT,
): List<FlashRect> {
    if (flash == null) return emptyList()
    val alpha = flashAlpha(ageMs)
    if (alpha <= 0f) return emptyList()
    return flash.rows
        .filter { it < rows }
        .map { y -> FlashRect(top = (rows - 1 - y) * cell, height = cell, alpha = alpha) }
}

/**
 * Opacity of the accent outline around the well when [flash] is [ageMs] old: the flash alpha for a
 * quad flash, and 0 for a null flash or a flash that is not a quad.
 */
internal fun quadBorderAlpha(flash: LineFlash?, ageMs: Float): Float {
    if (flash == null || !flash.quad) return 0f
    return flashAlpha(ageMs)
}

/**
 * The flash to show for a clear of [rows]. Null when no rows were cleared. The flash is a quad when
 * four rows were cleared.
 */
internal fun lineFlashFor(rows: List<Int>): LineFlash? {
    if (rows.isEmpty()) return null
    return LineFlash(rows, rows.size == QUAD_ROW_COUNT)
}
