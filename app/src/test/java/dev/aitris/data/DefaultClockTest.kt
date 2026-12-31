package dev.stackfall.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.time.LocalDate
import java.util.TimeZone
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The clock that production uses: the local date. At every instant at least one of the two zones,
 * 14 hours ahead of UTC and 12 behind it, has another date than UTC, so a UTC day fails whatever
 * the time of day and the zone of the machine.
 */
class DefaultClockTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val machineZone = TimeZone.getDefault()

    @After
    fun restoreTheZone() = TimeZone.setDefault(machineZone)

    private fun TestScope.newGraph() = AppGraph(
        PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "clock.preferences_pb") },
        ),
    )

    private fun assertIsTheLocalDay(today: () -> Long) {
        for (zone in listOf("Pacific/Kiritimati", "Etc/GMT+12")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            val before = LocalDate.now().toEpochDay()
            val day = today()
            val after = LocalDate.now().toEpochDay()
            assertTrue(day in before..after, "$zone: $day is not in $before..$after")
        }
    }

    @Test
    fun theDayOfAnAppGraphIsTheLocalDateAlsoAfterAChangeOfZone() = runTest {
        val graph = newGraph()

        assertIsTheLocalDay(graph.today)
    }

    @Test
    fun theDefaultDayIsTheLocalDate() {
        assertIsTheLocalDay { epochDay() }
    }
}
