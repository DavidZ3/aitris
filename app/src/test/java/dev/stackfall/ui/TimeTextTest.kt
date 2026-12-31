package dev.stackfall.ui

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class TimeTextTest {

    @Test
    fun formatsMinutesSecondsAndHundredthsCutOff() {
        val expected = mapOf(
            0L to "0:00.00",
            9L to "0:00.00",
            10L to "0:00.01",
            999L to "0:00.99",
            1_000L to "0:01.00",
            59_999L to "0:59.99",
            60_000L to "1:00.00",
            61_230L to "1:01.23",
            600_000L to "10:00.00",
            3_600_000L to "60:00.00",
        )

        for ((ms, text) in expected) assertEquals(text, timeText(ms), "$ms ms")
    }

    @Test
    fun theHudShowsTenthsCutOffAndNoFractionFromTenMinutesOn() {
        val expected = mapOf(
            0L to "0:00.0",
            99L to "0:00.0",
            7_899L to "0:07.8",
            61_290L to "1:01.2",
            599_999L to "9:59.9",
            600_000L to "10:00",
            601_999L to "10:01",
            3_725_999L to "62:05",
        )

        for ((ms, text) in expected) assertEquals(text, hudTimeText(ms), "$ms ms")
    }

    @Test
    fun doesNotFollowTheLanguageOfThePhone() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))

            assertEquals("1:01.23", timeText(61_230))
            assertEquals("62:05", hudTimeText(3_725_999))
        } finally {
            Locale.setDefault(original)
        }
    }
}
