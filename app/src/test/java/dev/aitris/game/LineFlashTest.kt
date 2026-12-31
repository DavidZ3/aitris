package dev.stackfall.game

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit tests for the line-clear flash. Expected values come from the issue (#30): the flash lasts
 * 250 ms, starts at alpha 0.6, fades linearly, and row `y` is drawn at screen row `19 - y`.
 */
class LineFlashTest {

    @Test
    fun alphaIsZeroPointSixAtTheStartOfTheFlash() {
        assertEquals(0.6f, flashAlpha(0f), TOLERANCE)
    }

    @Test
    fun alphaFadesLinearlySoItIsHalfOfTheStartAtHalfwayThrough() {
        assertEquals(0.3f, flashAlpha(125f), TOLERANCE)
    }

    @Test
    fun alphaIsZeroExactlyWhenTheFlashEnds() {
        assertEquals(0f, flashAlpha(250f), TOLERANCE)
    }

    @Test
    fun alphaIsZeroAfterTheFlashEnds() {
        assertEquals(0f, flashAlpha(300f), TOLERANCE)
    }

    @Test
    fun alphaIsZeroBeforeTheFlashStarts() {
        assertEquals(0f, flashAlpha(-1f), TOLERANCE)
    }

    @Test
    fun clearedRowsAreDrawnAtTheirScreenRowsAtTheCurrentAlpha() {
        // Rows 0 and 3 at 100 ms: alpha 0.6 * (1 - 100 / 250) = 0.36. Screen rows 19 and 16, cell 10.
        val flash = LineFlash(rows = listOf(0, 3), quad = false)
        val rects = flashRows(flash, ageMs = 100f, cell = 10f)
        assertEquals(2, rects.size)
        assertRect(FlashRect(top = 190f, height = 10f, alpha = 0.36f), rects[0])
        assertRect(FlashRect(top = 160f, height = 10f, alpha = 0.36f), rects[1])
    }

    @Test
    fun topVisibleRowIsDrawnAtTheTopOfTheWell() {
        val flash = LineFlash(rows = listOf(19), quad = false)
        val rects = flashRows(flash, ageMs = 0f, cell = 10f)
        assertRect(FlashRect(top = 0f, height = 10f, alpha = 0.6f), rects.single())
    }

    @Test
    fun rowsAtOrAboveTheVisibleHeightAreSkipped() {
        val flash = LineFlash(rows = listOf(19, 20, 25), quad = false)
        val rects = flashRows(flash, ageMs = 0f, cell = 10f)
        assertEquals(1, rects.size)
        assertRect(FlashRect(top = 0f, height = 10f, alpha = 0.6f), rects.single())
    }

    @Test
    fun rectHeightAndTopScaleWithTheCellSize() {
        val flash = LineFlash(rows = listOf(0), quad = false)
        val rects = flashRows(flash, ageMs = 0f, cell = 32f)
        assertRect(FlashRect(top = 608f, height = 32f, alpha = 0.6f), rects.single())
    }

    @Test
    fun noRectsWhenThereIsNoFlash() {
        assertTrue(flashRows(null, ageMs = 0f, cell = 10f).isEmpty())
    }

    @Test
    fun noRectsOnceTheFlashHasExpired() {
        val flash = LineFlash(rows = listOf(0), quad = false)
        assertTrue(flashRows(flash, ageMs = 300f, cell = 10f).isEmpty())
    }

    @Test
    fun noRectsExactlyAtTheEndOfTheFlashBecauseAlphaIsZero() {
        val flash = LineFlash(rows = listOf(0), quad = false)
        assertTrue(flashRows(flash, ageMs = 250f, cell = 10f).isEmpty())
    }

    @Test
    fun noRectsBeforeTheFlashStarts() {
        val flash = LineFlash(rows = listOf(0), quad = false)
        assertTrue(flashRows(flash, ageMs = -1000f, cell = 10f).isEmpty())
    }

    @Test
    fun quadBorderFadesWithTheFlashForAFourLineClear() {
        val flash = LineFlash(rows = listOf(0, 1, 2, 3), quad = true)
        assertEquals(0.36f, quadBorderAlpha(flash, ageMs = 100f), TOLERANCE)
    }

    @Test
    fun quadBorderIsNotDrawnForAClearThatIsNotAQuad() {
        val flash = LineFlash(rows = listOf(0, 1, 2), quad = false)
        assertEquals(0f, quadBorderAlpha(flash, ageMs = 100f), 0f)
    }

    @Test
    fun quadBorderIsNotDrawnWithoutAFlash() {
        assertEquals(0f, quadBorderAlpha(null, ageMs = 100f), 0f)
    }

    @Test
    fun quadBorderIsGoneOnceTheFlashHasExpired() {
        val flash = LineFlash(rows = listOf(0, 1, 2, 3), quad = true)
        assertEquals(0f, quadBorderAlpha(flash, ageMs = 300f), 0f)
    }

    @Test
    fun fourClearedRowsMakeAQuadFlash() {
        assertFlash(listOf(0, 1, 2, 3), quad = true, lineFlashFor(listOf(0, 1, 2, 3)))
    }

    @Test
    fun threeClearedRowsMakeAFlashThatIsNotAQuad() {
        assertFlash(listOf(0, 1, 2), quad = false, lineFlashFor(listOf(0, 1, 2)))
    }

    @Test
    fun oneClearedRowMakesAFlashThatIsNotAQuad() {
        assertFlash(listOf(7), quad = false, lineFlashFor(listOf(7)))
    }

    @Test
    fun noClearedRowsMakeNoFlash() {
        assertNull(lineFlashFor(emptyList()))
    }

    @Test
    fun twoClearsOfTheSameRowAreTwoFlashes() {
        // The screen restarts the fade when the flash changes, so equal flashes would hide the second.
        assertNotEquals(lineFlashFor(listOf(0)), lineFlashFor(listOf(0)))
    }

    private fun assertFlash(rows: List<Int>, quad: Boolean, flash: LineFlash?) {
        assertNotNull(flash)
        assertEquals(rows, flash.rows)
        assertEquals(quad, flash.quad)
    }

    private fun assertRect(expected: FlashRect, actual: FlashRect) {
        assertEquals(expected.top, actual.top, TOLERANCE)
        assertEquals(expected.height, actual.height, TOLERANCE)
        assertEquals(expected.alpha, actual.alpha, TOLERANCE)
    }

    private companion object {
        const val TOLERANCE = 1e-4f
    }
}
