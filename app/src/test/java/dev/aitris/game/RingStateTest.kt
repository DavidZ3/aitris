package dev.aitris.game

import dev.aitris.engine.GameMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** The number in the progress ring and how full the ring is. */
class RingStateTest {

    @Test
    fun marathonShowsTheLevelAndTheLinesTowardsTheNextOne() {
        assertEquals(RingState("LEVEL", 12, 0.8f), ringState(GameMode.MARATHON, 12, 118, null, null))
        assertEquals(RingState("LEVEL", 2, 0f), ringState(GameMode.MARATHON, 2, 10, null, null))
    }

    @Test
    fun zenShowsItsLevelWithoutProgress() {
        assertEquals(RingState("LEVEL", 1, 0f), ringState(GameMode.ZEN, 1, 18, null, null))
    }

    @Test
    fun aGoalShowsWhatIsLeftAndFillsUpToIt() {
        assertEquals(RingState("LEFT", 10, 0.75f), ringState(GameMode.SPRINT, 1, 30, 10, 40))
        // Cheese counts junk rows only, however many lines have been cleared.
        assertEquals(RingState("LEFT", 75, 0.25f), ringState(GameMode.CHEESE, 1, 60, 75, 100))
        assertEquals(RingState("LEFT", 0, 1f), ringState(GameMode.SPRINT, 1, 42, 0, 40))
    }
}
