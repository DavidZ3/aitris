package dev.aitris.game

import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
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

    @Test
    fun theFirstMarathonAndZenGameStartAtTheChosenLevel() {
        for (mode in listOf(GameMode.MARATHON, GameMode.ZEN)) {
            for (level in listOf(1, 7, 20)) {
                assertEquals(level, newGameConfig(mode, null, level) { 7L }.startLevel)
            }
        }
    }

    @Test
    fun aSprintStartsAtLevelOneWhateverIsChosen() {
        assertEquals(1, newGameConfig(GameMode.SPRINT, null, 20) { 7L }.startLevel)
        val previous = GameConfig(seed = 1L, mode = GameMode.SPRINT)
        assertEquals(1, newGameConfig(GameMode.MARATHON, previous, 20) { 7L }.startLevel)
    }

    @Test
    fun aCheeseGameStartsAtLevelOneWhateverIsChosen() {
        assertEquals(1, newGameConfig(GameMode.CHEESE, null, 20) { 7L }.startLevel)
        val previous = GameConfig(seed = 1L, mode = GameMode.CHEESE)
        assertEquals(1, newGameConfig(GameMode.MARATHON, previous, 20) { 7L }.startLevel)
    }

    /** "Restart" and "Play again", also after "Continue" with another level than the chosen one. */
    @Test
    fun aReplacedGameKeepsItsStartLevel() {
        for (mode in listOf(GameMode.MARATHON, GameMode.ZEN)) {
            for (level in listOf(1, 12)) {
                val previous = GameConfig(seed = 1L, startLevel = level, mode = mode)

                assertEquals(level, newGameConfig(GameMode.MARATHON, previous, 5) { 7L }.startLevel)
            }
        }
    }
}
