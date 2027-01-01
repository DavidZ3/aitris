package dev.aitris.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The order of a table of times, which is the same for every mode. */
class BestTimeTest {

    /** Ten times 10 000 to 100 000 ms, set at epochs 1 to 10. */
    private val full = (1..10).map { SprintResult(it * 10_000L, it.toLong()) }

    private fun assertInserted(new: SprintResult, place: Int) {
        val (updated, at) = insertBestTime(full, new)

        assertEquals(place, at)
        assertEquals(full.take(place - 1) + new + full.drop(place - 1).dropLast(1), updated)
    }

    @Test
    fun aFasterTimeTakesItsPlaceAndTheSlowestDropsOut() {
        assertInserted(SprintResult(9_999, 99), place = 1)
        assertInserted(SprintResult(55_000, 99), place = 6)
    }

    @Test
    fun aTimeThatIsNotFasterThanTheTenthIsNotTaken() {
        for (new in listOf(SprintResult(100_000, 99), SprintResult(100_001, 99))) {
            val (updated, place) = insertBestTime(full, new)

            assertNull(place)
            assertEquals(full, updated)
        }
    }

    @Test
    fun ofTwoEqualTimesTheEarlierDateIsFirst() {
        assertInserted(SprintResult(30_000, 99), place = 4)
        assertInserted(SprintResult(30_000, 0), place = 3)
    }

    @Test
    fun anEntryEqualInBothValuesGoesAfterTheOneThatWasThere() {
        assertInserted(SprintResult(30_000, 3), place = 4)
    }

    @Test
    fun theFirstTimeOfAnEmptyListIsFirst() {
        val new = SprintResult(61_230, 5)

        assertEquals(listOf(new) to 1, insertBestTime(emptyList(), new))
    }
}
