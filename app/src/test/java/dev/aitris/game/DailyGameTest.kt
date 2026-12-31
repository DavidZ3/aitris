package dev.stackfall.game

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.stackfall.MainDispatcherRule
import dev.stackfall.data.AppGraph
import dev.stackfall.data.GameOverSummary
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import java.io.File
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val DAY = 20816L

/**
 * A daily game across midnight, with a clock the test turns: the ViewModel, the config of new games
 * and the app's records over one DataStore.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DailyGameTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private var today = DAY

    private fun GameViewModel.dropToGameOver() {
        advanceFrame(0)
        var time = 0L
        var frames = 0
        while (state.value.status != GameStatus.GAME_OVER && frames++ < 500) {
            onInput(Input.HardDrop)
            time += 16_000_000
            advanceFrame(time)
        }
        assertEquals(GameStatus.GAME_OVER, state.value.status)
    }

    @Test
    fun aDailyGameContinuedRestartedAndFinishedAfterMidnightStaysOnItsDay() = runTest {
        val graph = AppGraph(
            PreferenceDataStoreFactory.create(scope = backgroundScope) {
                File(tempFolder.root, "daily.preferences_pb")
            },
            today = { today },
        )
        val factory = { previous: GameConfig? ->
            newGameConfig(GameMode.DAILY, previous, today = graph.today) { 7L }
        }
        val expected = GameConfig(seed = DAY, mode = GameMode.DAILY)
        val first = GameViewModel(factory, graph.records)
        first.start()
        first.pause()
        val saved = checkNotNull(graph.loadSavedGame())
        assertEquals(expected, saved.config)

        today = DAY + 1
        val continued = GameViewModel(
            { previous -> newGameConfig(GameMode.MARATHON, previous, today = graph.today) { 7L } },
            graph.records,
            initialGame = saved,
        )
        continued.resume()
        continued.dropToGameOver()
        assertEquals(
            GameOverSummary.Daily(best = continued.state.value.score, isNewBest = true, isToday = false),
            continued.gameOverSummary.first { it != GameOverSummary.None },
        )
        continued.restart()
        continued.pause()

        assertEquals(expected, checkNotNull(graph.loadSavedGame()).config)
        assertEquals(listOf(DAY), graph.dailyScores.scores.first().map { it.epochDay })
    }
}
