package dev.aitris.game

import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** [GameViewModel.goal], which the ring of the side layout fills toward. */
class GoalTest {

    @Test
    fun itIsTheGoalOfTheModeAndNoneWithoutOne() {
        val goals = GameMode.entries.associateWith { mode ->
            GameViewModel(configFactory = { GameConfig(seed = 1L, mode = mode, sprintGoal = 41, cheeseGoal = 13) }).goal
        }

        assertEquals(
            mapOf(GameMode.MARATHON to null, GameMode.SPRINT to 41, GameMode.CHEESE to 13, GameMode.ZEN to null),
            goals,
        )
    }
}
