package dev.stackfall.game

import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NewGameConfigTest {
    @Test
    fun theFirstGameGetsTheChosenMode() {
        assertEquals(GameConfig(seed = 7L, mode = GameMode.ZEN), newGameConfig(GameMode.ZEN, null) { 7L })
        assertEquals(GameConfig(seed = 7L, mode = GameMode.MARATHON), newGameConfig(GameMode.MARATHON, null) { 7L })
    }

    @Test
    fun aReplacedZenGameStaysZenWithANewSeed() {
        val previous = GameConfig(seed = 1L, mode = GameMode.ZEN)

        assertEquals(GameConfig(seed = 8L, mode = GameMode.ZEN), newGameConfig(GameMode.MARATHON, previous) { 8L })
    }

    @Test
    fun aReplacedSprintGameStaysSprintWithANewSeed() {
        val previous = GameConfig(seed = 1L, mode = GameMode.SPRINT)

        assertEquals(GameConfig(seed = 8L, mode = GameMode.SPRINT), newGameConfig(GameMode.MARATHON, previous) { 8L })
    }

    @Test
    fun aReplacedMarathonGameStaysMarathonWhateverTheModeAskedFor() {
        val previous = GameConfig(seed = 1L, mode = GameMode.MARATHON)

        assertEquals(GameConfig(seed = 8L, mode = GameMode.MARATHON), newGameConfig(GameMode.ZEN, previous) { 8L })
    }

    @Test
    fun withoutASeedSourceTheSeedIsTheNanoTime() {
        val before = System.nanoTime()
        val seed = newGameConfig(GameMode.ZEN, null).seed
        val after = System.nanoTime()

        assertTrue(seed - before >= 0 && after - seed >= 0, "$seed is not between $before and $after")
    }
}
