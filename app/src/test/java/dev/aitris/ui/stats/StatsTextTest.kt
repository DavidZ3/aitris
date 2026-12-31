package dev.stackfall.ui.stats

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class StatsTextTest {

    @Test
    fun playTimeIsWholeMinutesCutOffAndHoursFromSixtyMinutes() {
        val expected = listOf(
            0L to "0 min",
            59_999L to "0 min",
            60_000L to "1 min",
            3_599_999L to "59 min",
            3_600_000L to "1 h 0 min",
            45_240_000L to "12 h 34 min",
            360_000_000L to "100 h 0 min",
            10_000_000_000L to "2777 h 46 min",
        )

        assertEquals(expected, expected.map { (ms, _) -> ms to playTimeText(ms) })
    }

    @Test
    fun piecesPerSecondHasTwoDecimalsRoundedHalfUp() {
        assertEquals("-", piecesPerSecondText(null))
        assertEquals("0.00", piecesPerSecondText(0.0))
        assertEquals("0.33", piecesPerSecondText(1.0 / 3))
        assertEquals("0.67", piecesPerSecondText(2.0 / 3))
        assertEquals("1.13", piecesPerSecondText(1.125))
        assertEquals("1.25", piecesPerSecondText(1.25))
        assertEquals("12.00", piecesPerSecondText(12.0))
    }

    @Test
    fun neitherTextFollowsThePhonesLanguage() {
        val original = Locale.getDefault()
        try {
            for (tag in listOf("ar-EG", "de-DE")) {
                Locale.setDefault(Locale.forLanguageTag(tag))

                assertEquals("1.25", piecesPerSecondText(1.25), tag)
                assertEquals("12 h 34 min", playTimeText(45_240_000L), tag)
            }
        } finally {
            Locale.setDefault(original)
        }
    }
}
