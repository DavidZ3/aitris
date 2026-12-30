package dev.stackfall.nav

import androidx.lifecycle.SavedStateHandle
import dev.stackfall.MainDispatcherRule
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.SavedGame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule

class GameRouteViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val saved = Game(GameConfig(seed = 42)).apply { start() }.save()

    /** A load that answers with [answer] and counts how often it was asked. */
    private class FakeLoad {
        val answer = CompletableDeferred<SavedGame?>()
        var calls = 0

        suspend fun load(): SavedGame? {
            calls++
            return answer.await()
        }
    }

    @Test
    fun aNewGameDestinationStartsANewGameAtOnce() {
        val route = GameRouteViewModel(SavedStateHandle(), load = null)

        assertFalse(route.restored)
        assertEquals(GameStart(saved = null), route.start.value)
    }

    @Test
    fun aContinueDestinationOpensNothingUntilTheSavedGameHasLoadedOnce() {
        val load = FakeLoad()
        val route = GameRouteViewModel(SavedStateHandle(), load::load)
        assertNull(route.start.value)

        load.answer.complete(saved)

        assertEquals(GameStart(saved), route.start.value)
        assertEquals(1, load.calls)
    }

    @Test
    fun loadedWithNothingThereIsNotTheSameAsLoading() {
        val load = FakeLoad()
        val route = GameRouteViewModel(SavedStateHandle(), load::load)

        load.answer.complete(null)

        assertEquals(GameStart(saved = null), route.start.value)
    }

    @Test
    fun theHandleOfADeadProcessOpensNoNewGame() {
        val handle = SavedStateHandle()
        GameRouteViewModel(handle, load = null)

        val again = GameRouteViewModel(handle, load = null)

        assertTrue(again.restored)
        assertNull(again.start.value)
    }

    @Test
    fun theDestinationIsMarkedBeforeItsSavedGameHasLoaded() {
        val handle = SavedStateHandle()
        GameRouteViewModel(handle, FakeLoad()::load)
        val load = FakeLoad()

        val again = GameRouteViewModel(handle, load::load)

        assertTrue(again.restored)
        assertNull(again.start.value)
        assertEquals(0, load.calls)
    }
}
