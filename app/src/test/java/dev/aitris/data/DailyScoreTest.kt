package dev.stackfall.data

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class DailyScoreTest {

    private fun clock(instant: String, zone: String) = Clock.fixed(Instant.parse(instant), ZoneId.of(zone))

    private fun entry(day: Long, score: Long = 100L) = DailyScore(day, score, lines = 3, level = 1)

    @Test
    fun theDayIsTheLocalDateAheadOfUtc() {
        assertEquals(20816L, epochDay(clock("2026-12-28T20:00:00Z", "Australia/Sydney")))
    }

    @Test
    fun theDayIsTheLocalDateBehindUtc() {
        assertEquals(20815L, epochDay(clock("2026-12-29T03:00:00Z", "America/Los_Angeles")))
    }

    @Test
    fun theFirstGameOfADayIsANewBestEvenWithoutAPoint() {
        val (table, result) = insertDailyScore(emptyList(), entry(20816, score = 0))

        assertEquals(listOf(entry(20816, score = 0)), table)
        assertEquals(DailyResult(best = 0, isNewBest = true), result)
    }

    @Test
    fun aHigherScoreReplacesTheEntryOfItsDay() {
        val better = DailyScore(20816, 101, lines = 9, level = 2)

        val (table, result) = insertDailyScore(listOf(entry(20816), entry(20815)), better)

        assertEquals(listOf(better, entry(20815)), table)
        assertEquals(DailyResult(best = 101, isNewBest = true), result)
    }

    @Test
    fun anEqualOrLowerScoreNeverReplacesTheEntry() {
        for (score in listOf(100L, 99L)) {
            val current = listOf(entry(20816))

            val (table, result) = insertDailyScore(current, DailyScore(20816, score, lines = 9, level = 2))

            assertEquals(current, table, "score $score")
            assertEquals(DailyResult(best = 100, isNewBest = false), result, "score $score")
        }
    }

    @Test
    fun anOlderDayFinishedLateLandsInItsPlace() {
        val (table, result) = insertDailyScore(listOf(entry(20817), entry(20815)), entry(20816, score = 5))

        assertEquals(listOf(entry(20817), entry(20816, score = 5), entry(20815)), table)
        assertEquals(DailyResult(best = 5, isNewBest = true), result)
    }

    @Test
    fun theSixtyFirstDayDropsTheOldestOne() {
        var table = emptyList<DailyScore>()
        for (day in 1L..60L) table = insertDailyScore(table, entry(day)).first
        assertEquals((60L downTo 1L).toList(), table.map { it.epochDay })

        table = insertDailyScore(table, entry(61)).first

        assertEquals((61L downTo 2L).toList(), table.map { it.epochDay })
    }
}
