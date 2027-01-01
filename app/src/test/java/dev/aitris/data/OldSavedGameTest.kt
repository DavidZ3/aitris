package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.input.SwipeSensitivity
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A paused daily game, byte for byte as the version before #256 wrote it. */
private val OLD_DAILY_GAME = """{"config":{"seed":20819,"startLevel":1,"dasMs":170,"arrMs":50,""" +
    """"lockDelayMs":500,"maxLockResets":15,"softDropFactor":20,"previewSize":5,"mode":"DAILY"},""" +
    """"boardText":"""" + """..........\n""".repeat(37) + """...IIII...\n...J......\n...JJJ....",""" +
    """"active":{"type":"L","rotation":"SPAWN","x":3,"y":17},"hold":"O","holdAvailable":true,""" +
    """"preview":["Z","T","S","S","J"],"bagRemaining":["I","T","L","Z","O"],"rngState":7681369315911541327,""" +
    """"score":70,"lines":0,"level":1,"combo":-1,"backToBack":false,"elapsedMs":248,""" +
    """"gravityAccumulator":216.0,"lowestY":17,"lockTimerMs":0,"lockResets":0,"stats":{"pieces":2}}"""

/** The daily scores as the version before #256 wrote them. */
private const val OLD_DAILY_SCORES =
    """[{"epochDay":20819,"score":12345,"lines":31,"level":4},{"epochDay":20818,"score":900,"lines":9,"level":1}]"""

/** What an update finds on a phone that has played the daily challenge (#256). */
class OldSavedGameTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val savedKey = stringPreferencesKey("saved_game")
    private val dailyKey = stringPreferencesKey("daily_scores")

    private suspend fun TestScope.oldData(): DataStore<Preferences> {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(folder.root, "old.preferences_pb")
        }
        store.edit {
            it[savedKey] = OLD_DAILY_GAME
            it[dailyKey] = OLD_DAILY_SCORES
            it[stringPreferencesKey("high_scores")] = """[{"score":4200,"level":4,"lines":31,"epochMillis":5}]"""
            it[stringPreferencesKey("sprint_times")] = """[{"elapsedMs":61230,"epochMillis":6}]"""
            it[stringPreferencesKey("lifetime_stats")] = """{"gamesPlayed":7,"totalScore":17445,"bestScore":12345}"""
            for (name in listOf("haptics", "sound", "music", "ghost")) it[booleanPreferencesKey(name)] = false
            it[stringPreferencesKey("swipe_sensitivity")] = "HIGH"
        }
        return store
    }

    private suspend fun DataStore<Preferences>.values() = data.first().asMap().mapKeys { it.key.name }

    @Test
    fun theOldSavedGameIsNotOfferedAndNothingIsChangedByLooking() = runTest {
        val store = oldData()
        val before = store.values()
        val graph = AppGraph(store)

        assertFalse(graph.hasSavedGame.first())
        assertNull(graph.loadSavedGame())

        assertEquals(before, store.values())
    }

    @Test
    fun theOtherDataOfTheOldVersionIsReadAsBefore() = runTest {
        val graph = AppGraph(oldData())

        assertEquals(listOf(HighScore(4200, 4, 31, 5)), graph.highScores.scores.first())
        assertEquals(listOf(SprintResult(61_230, 6)), graph.sprintTimes.times.first())
        assertEquals(LifetimeStats(gamesPlayed = 7, totalScore = 17445, bestScore = 12345), graph.stats.stats.first())
        val settings = GameSettings(
            haptics = false,
            sound = false,
            music = false,
            ghost = false,
            swipeSensitivity = SwipeSensitivity.HIGH,
        )
        assertEquals(settings, graph.settings.settings.first())
    }

    /** "Play" from the menu abandons the saved game before the new one records anything. */
    @Test
    fun aNewGameTakesThePlaceOfTheOldOneAndTheDailyScoresStay() = runTest {
        val store = oldData()
        val before = store.values()
        val graph = AppGraph(store)

        graph.records.onAbandoned()

        assertEquals(before - "saved_game", store.values())

        val game = Game(GameConfig(seed = 1L))
        game.start()
        game.pause()
        graph.records.onPaused(game.save())

        assertTrue(graph.hasSavedGame.first())
        assertEquals(game.save(), graph.loadSavedGame())
        assertEquals(OLD_DAILY_SCORES, store.values()["daily_scores"])
    }

    @Test
    fun aNewGameCanBeSavedStraightOverTheOldOne() = runTest {
        val graph = AppGraph(oldData())
        val game = Game(GameConfig(seed = 1L))
        game.start()
        game.pause()

        graph.records.onPaused(game.save())

        assertEquals(game.save(), graph.loadSavedGame())
    }
}
