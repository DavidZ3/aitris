package dev.stackfall.game

import dev.stackfall.data.GameOverSummary
import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameOverReason
import dev.stackfall.engine.GameStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class GameOverTextTest {

    private fun over(mode: GameMode, reason: GameOverReason) =
        Game(GameConfig(seed = 1L, mode = mode)).snapshot().copy(
            status = GameStatus.GAME_OVER,
            gameOverReason = reason,
            score = 12345,
            level = 4,
            lines = 31,
            elapsedMs = 61_230,
        )

    private val reached = over(GameMode.SPRINT, GameOverReason.GOAL_REACHED).copy(lines = 40)

    @Test
    fun aMarathonShowsScoreLevelAndLines() {
        val expected = GameOverText("Game over", "12345", "Level 4  ·  31 lines", null)

        for (mode in listOf(GameMode.MARATHON, GameMode.ZEN)) {
            for (summary in listOf(GameOverSummary.None, GameOverSummary.Score(null))) {
                assertEquals(expected, gameOverText(over(mode, GameOverReason.BLOCK_OUT), summary))
            }
        }
    }

    @Test
    fun aMarathonScoreInTheTableAddsItsRank() {
        val text = gameOverText(over(GameMode.MARATHON, GameOverReason.LOCK_OUT), GameOverSummary.Score(3))

        assertEquals(GameOverText("Game over", "12345", "Level 4  ·  31 lines", "New high score! #3"), text)
    }

    private fun dailyText(summary: GameOverSummary) =
        gameOverText(over(GameMode.DAILY, GameOverReason.BLOCK_OUT), summary)

    private fun expectedDaily(note: String?) = GameOverText("Game over", "12345", "Level 4  ·  31 lines", note)

    @Test
    fun aNewDailyBestOfTodaySaysSo() {
        val summary = GameOverSummary.Daily(best = 12345, isNewBest = true, isToday = true)

        assertEquals(expectedDaily("New best today!"), dailyText(summary))
    }

    @Test
    fun aNewDailyBestOfAnEarlierDaySaysThat() {
        val summary = GameOverSummary.Daily(best = 12345, isNewBest = true, isToday = false)

        assertEquals(expectedDaily("New best for that day!"), dailyText(summary))
    }

    @Test
    fun aDailyScoreBelowTheBestOfTodayShowsTheBest() {
        val summary = GameOverSummary.Daily(best = 20_000, isNewBest = false, isToday = true)

        assertEquals(expectedDaily("Best today: 20000"), dailyText(summary))
    }

    @Test
    fun aDailyScoreBelowTheBestOfAnEarlierDayShowsThat() {
        val summary = GameOverSummary.Daily(best = 20_000, isNewBest = false, isToday = false)

        assertEquals(expectedDaily("Best that day: 20000"), dailyText(summary))
    }

    @Test
    fun aDailyGameHasNoNoteWhileItsBestIsNotKnown() {
        assertEquals(expectedDaily(null), dailyText(GameOverSummary.None))
    }

    @Test
    fun aReachedGoalShowsTheTimeBeforeTheStoreHasAnswered() {
        val expected = GameOverText("Sprint complete", "1:01.23", "40 lines", null)

        assertEquals(expected, gameOverText(reached, GameOverSummary.None))
        assertEquals(expected, gameOverText(reached, GameOverSummary.SprintPlace(null)))
    }

    @Test
    fun aTimeInTheTableAddsItsPlace() {
        val text = gameOverText(reached, GameOverSummary.SprintPlace(1))

        assertEquals(GameOverText("Sprint complete", "1:01.23", "40 lines", "New best time! #1"), text)
    }

    @Test
    fun aClearThatPassesTheGoalShowsAllItsLines() {
        val text = gameOverText(reached.copy(lines = 43), GameOverSummary.SprintPlace(null))

        assertEquals("43 lines", text.detail)
    }

    @Test
    fun aMissedGoalShowsTheLines() {
        val expected = GameOverText("Game over", "27 lines", "Goal not reached", null)

        for (reason in listOf(GameOverReason.BLOCK_OUT, GameOverReason.LOCK_OUT)) {
            val snapshot = over(GameMode.SPRINT, reason).copy(lines = 27)
            for (summary in listOf(GameOverSummary.None, GameOverSummary.SprintPlace(1))) {
                assertEquals(expected, gameOverText(snapshot, summary))
            }
        }
    }
}
