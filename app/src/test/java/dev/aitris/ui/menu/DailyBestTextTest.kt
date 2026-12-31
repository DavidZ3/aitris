package dev.stackfall.ui.menu

import dev.stackfall.data.DailyScore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val TODAY = 20816L

class DailyBestTextTest {

    private fun entry(day: Long, score: Long) = DailyScore(day, score, lines = 31, level = 4)

    @Test
    fun thereIsNoTextBeforeTheScoresHaveLoaded() {
        assertNull(dailyBestText(null, TODAY))
    }

    @Test
    fun aDayWithoutAnEntryIsNotPlayedYet() {
        assertEquals("Not played yet", dailyBestText(emptyList(), TODAY))
        assertEquals("Not played yet", dailyBestText(listOf(entry(TODAY - 1, 999)), TODAY))
    }

    @Test
    fun theBestOfTodayIsShownAndNoOtherDays() {
        val scores = listOf(entry(TODAY + 1, 99_999), entry(TODAY, 12_345), entry(TODAY - 1, 88_888))

        assertEquals("Best today: 12345", dailyBestText(scores, TODAY))
    }

    @Test
    fun aScoreOfZeroCountsAsPlayed() {
        assertEquals("Best today: 0", dailyBestText(listOf(entry(TODAY, 0)), TODAY))
    }
}
