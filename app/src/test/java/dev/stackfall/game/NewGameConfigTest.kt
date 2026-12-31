package dev.stackfall.game

import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import java.time.LocalDate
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
    fun aNewDailyGameIsSeededWithToday() {
        assertEquals(
            GameConfig(seed = 20816L, mode = GameMode.DAILY),
            newGameConfig(GameMode.DAILY, null, today = { 20816L }) { 7L },
        )
    }

    /** Restart and Play again after midnight replay the day of the game they replace. */
    @Test
    fun aReplacedDailyGameKeepsItsDayAfterMidnight() {
        val previous = GameConfig(seed = 20816L, mode = GameMode.DAILY)

        assertEquals(previous, newGameConfig(GameMode.MARATHON, previous, today = { 20817L }) { 7L })
    }

    @Test
    fun aReplacedZenGameDoesNotBecomeDaily() {
        val previous = GameConfig(seed = 1L, mode = GameMode.ZEN)

        assertEquals(
            GameConfig(seed = 7L, mode = GameMode.ZEN),
            newGameConfig(GameMode.DAILY, previous, today = { 20816L }) { 7L },
        )
    }

    @Test
    fun withoutAClockADailyGameIsSeededWithTheLocalDate() {
        val before = LocalDate.now().toEpochDay()
        val seed = newGameConfig(GameMode.DAILY, null).seed
        val after = LocalDate.now().toEpochDay()

        assertTrue(seed in before..after, "$seed is not today")
    }

    @Test
    fun withoutASeedSourceTheSeedIsTheNanoTime() {
        val before = System.nanoTime()
        val seed = newGameConfig(GameMode.ZEN, null).seed
        val after = System.nanoTime()

        assertTrue(seed - before >= 0 && after - seed >= 0, "$seed is not between $before and $after")
    }
}
