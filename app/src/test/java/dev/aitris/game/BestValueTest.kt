package dev.aitris.game

import dev.aitris.data.NoGameRecords
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.Input
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/** The best score or time is read as a game opens, and at no other time. */
@OptIn(ExperimentalCoroutinesApi::class)
class BestValueTest {

    private val asked = mutableListOf<GameMode>()

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun viewModel(load: suspend (GameMode) -> Long?) = GameViewModel(
        configFactory = { GameConfig(seed = 1L, mode = GameMode.SPRINT) },
        records = NoGameRecords,
        loadBest = load,
    )

    @Test
    fun itIsReadOnceForTheModeAndNotWhilePlaying() {
        val viewModel = viewModel { mode ->
            asked += mode
            92_700L
        }

        viewModel.start()
        viewModel.advanceFrame(0L)
        viewModel.onInput(Input.HardDrop)
        viewModel.advanceFrame(16_000_000L)
        viewModel.pause()
        viewModel.resume()

        assertEquals(listOf(GameMode.SPRINT), asked)
        assertEquals(92_700L, viewModel.best.value)
    }

    @Test
    fun aNewGameReadsItAgain() {
        var stored: Long? = null
        val viewModel = viewModel { stored }
        assertNull(viewModel.best.value)

        stored = 50_000L
        viewModel.restart()

        assertEquals(50_000L, viewModel.best.value)
    }

    @Test
    fun aLateAnswerForAnEarlierGameIsDropped() {
        val first = CompletableDeferred<Long?>()
        var calls = 0
        val viewModel = viewModel { if (calls++ == 0) first.await() else 50_000L }
        viewModel.restart()

        first.complete(92_700L)

        assertEquals(2, calls)
        assertEquals(50_000L, viewModel.best.value)
    }

    @Test
    fun aStoreThatCannotBeReadLeavesItEmpty() {
        val viewModel = viewModel { throw IOException("unreadable") }

        assertNull(viewModel.best.value)
    }
}
