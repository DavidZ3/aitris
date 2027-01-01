package dev.aitris.game

import dev.aitris.data.GameOverSummary
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameStats
import dev.aitris.engine.GameStatus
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
        val notes = mapOf(
            1 to "New high score!",
            2 to "2nd highest score",
            3 to "3rd highest score",
            4 to "4th highest score",
            10 to "10th highest score",
        )
        for ((rank, note) in notes) {
            val text = gameOverText(over(GameMode.MARATHON, GameOverReason.LOCK_OUT), GameOverSummary.Score(rank))

            assertEquals(GameOverText("Game over", "12345", "Level 4  ·  31 lines", note), text)
        }
    }

    @Test
    fun aReachedGoalShowsTheTimeBeforeTheStoreHasAnswered() {
        val expected = GameOverText("Sprint complete", "1:01.23", "40 lines", null)

        assertEquals(expected, gameOverText(reached, GameOverSummary.None))
        assertEquals(expected, gameOverText(reached, GameOverSummary.TimePlace(null)))
    }

    @Test
    fun aTimeInTheTableAddsItsPlace() {
        val notes = mapOf(
            1 to "New best time!",
            2 to "2nd best time",
            3 to "3rd best time",
            4 to "4th best time",
            10 to "10th best time",
        )
        for ((place, note) in notes) {
            val text = gameOverText(reached, GameOverSummary.TimePlace(place))

            assertEquals(GameOverText("Sprint complete", "1:01.23", "40 lines", note), text)
        }
    }

    @Test
    fun aClearThatPassesTheGoalShowsAllItsLines() {
        val text = gameOverText(reached.copy(lines = 43), GameOverSummary.TimePlace(null))

        assertEquals("43 lines", text.detail)
    }

    @Test
    fun aMissedGoalShowsTheLines() {
        val expected = GameOverText("Game over", "27 lines", "Goal not reached", null)

        for (reason in listOf(GameOverReason.BLOCK_OUT, GameOverReason.LOCK_OUT)) {
            val snapshot = over(GameMode.SPRINT, reason).copy(lines = 27)
            for (summary in listOf(GameOverSummary.None, GameOverSummary.TimePlace(1))) {
                assertEquals(expected, gameOverText(snapshot, summary))
            }
        }
    }

    private val cheese = over(GameMode.CHEESE, GameOverReason.GOAL_REACHED)
        .copy(lines = 131, linesLeft = 0, stats = GameStats(pieces = 474))

    @Test
    fun aReachedCheeseGoalShowsTheTimeAndThePieces() {
        val notes = mapOf(
            GameOverSummary.None to null,
            GameOverSummary.TimePlace(null) to null,
            GameOverSummary.TimePlace(1) to "New best time!",
            GameOverSummary.TimePlace(10) to "10th best time",
        )
        for ((summary, note) in notes) {
            assertEquals(GameOverText("Cheese complete", "1:01.23", "474 pieces", note), gameOverText(cheese, summary))
        }
    }

    /** The junk rows that are left, not the cleared lines, which also count rows of pieces. */
    @Test
    fun aMissedCheeseGoalShowsTheJunkThatIsLeft() {
        for (reason in listOf(GameOverReason.BLOCK_OUT, GameOverReason.LOCK_OUT)) {
            val text = gameOverText(cheese.copy(gameOverReason = reason, linesLeft = 73), GameOverSummary.None)

            assertEquals(GameOverText("Game over", "73 left", "Goal not reached", null), text)
        }
    }

    @Test
    fun everyCountOfLinesIsWorded() {
        for ((lines, words) in listOf(0 to "0 lines", 1 to "1 line", 2 to "2 lines")) {
            val marathon = over(GameMode.MARATHON, GameOverReason.BLOCK_OUT).copy(lines = lines)
            val sprint = over(GameMode.SPRINT, GameOverReason.BLOCK_OUT).copy(lines = lines)

            assertEquals("Level 4  ·  $words", gameOverText(marathon, GameOverSummary.None).detail)
            assertEquals(words, gameOverText(sprint, GameOverSummary.None).result)
            assertEquals(words, gameOverText(reached.copy(lines = lines), GameOverSummary.None).detail)
        }
    }
}
