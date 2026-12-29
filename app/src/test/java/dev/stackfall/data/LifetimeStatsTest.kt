package dev.stackfall.data

import dev.stackfall.engine.Game
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameMode
import dev.stackfall.engine.GameStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LifetimeStatsTest {

    /** All numbers differ, so a field added to the wrong total shows. */
    private val before = LifetimeStats(
        gamesPlayed = 2,
        totalScore = 5_000,
        bestScore = 3_000,
        totalLines = 40,
        singles = 10,
        doubles = 7,
        triples = 4,
        quads = 1,
        totalPieces = 200,
        totalPlayMs = 90_000,
    )

    private fun final(
        score: Long = 800,
        lines: Int = 23,
        elapsedMs: Long = 61_000,
        stats: GameStats = GameStats(pieces = 55, singles = 6, doubles = 5, triples = 3, quads = 2),
    ) = Game(GameConfig(seed = 1L)).snapshot()
        .copy(score = score, lines = lines, elapsedMs = elapsedMs, stats = stats)

    @Test
    fun aGameIsAddedToEveryTotal() {
        assertEquals(
            LifetimeStats(
                gamesPlayed = 3,
                totalScore = 5_800,
                bestScore = 3_000,
                totalLines = 63,
                singles = 16,
                doubles = 12,
                triples = 7,
                quads = 3,
                totalPieces = 255,
                totalPlayMs = 151_000,
            ),
            before.plus(GameMode.MARATHON, final()),
        )
    }

    @Test
    fun bestScoreIsTheHighestOfAllGamesButZen() {
        for (mode in GameMode.entries.filter { it != GameMode.ZEN }) {
            assertEquals(3_001, before.plus(mode, final(score = 3_001)).bestScore, "$mode higher")
            assertEquals(3_000, before.plus(mode, final(score = 3_000)).bestScore, "$mode equal")
            assertEquals(3_000, before.plus(mode, final(score = 2_999)).bestScore, "$mode lower")
        }
    }

    @Test
    fun aZenGameRaisesTheTotalsButNotTheBestScore() {
        val after = before.plus(GameMode.ZEN, final(score = 1_000_000))

        assertEquals(before.plus(GameMode.MARATHON, final(score = 1_000_000)).copy(bestScore = 3_000), after)
        assertEquals(1_005_000, after.totalScore)
        assertEquals(3, after.gamesPlayed)
    }

    @Test
    fun aGameWithoutAPieceOrAnyTimeCountsAsAGameOnly() {
        val nothing = final(score = 0, lines = 0, elapsedMs = 0, stats = GameStats())

        assertEquals(before.copy(gamesPlayed = 3), before.plus(GameMode.MARATHON, nothing))
        assertEquals(LifetimeStats(gamesPlayed = 1), LifetimeStats().plus(GameMode.ZEN, nothing))
    }

    @Test
    fun scoresAndPlayTimeBeyondTheIntRangeAreKept() {
        val big = final(score = 3_000_000_000L, elapsedMs = 2_500_000_000L)

        val after = LifetimeStats().plus(GameMode.MARATHON, big).plus(GameMode.MARATHON, big)

        assertEquals(6_000_000_000L, after.totalScore)
        assertEquals(3_000_000_000L, after.bestScore)
        assertEquals(5_000_000_000L, after.totalPlayMs)
    }

    private fun perSecond(pieces: Int, ms: Long) =
        LifetimeStats(totalPieces = pieces, totalPlayMs = ms).piecesPerSecond()

    @Test
    fun piecesPerSecondIsPiecesOverPlayTime() {
        assertEquals(1.0 / 3, perSecond(1, 3_000)!!, 1e-12)
        assertEquals(2.0 / 3, perSecond(2, 3_000)!!, 1e-12)
        assertEquals(1.25, perSecond(5, 4_000))
        assertEquals(0.0, perSecond(0, 4_000))
    }

    @Test
    fun piecesPerSecondDoesNotOverflowAfterMillionsOfPieces() {
        assertEquals(3.0, perSecond(3_000_000, 1_000_000_000L))
        assertEquals(0.5, perSecond(2_500_000, 5_000_000_000L))
    }

    @Test
    fun thereAreNoPiecesPerSecondBeforeAnyTimeHasBeenPlayed() {
        assertNull(perSecond(0, 0))
        assertNull(perSecond(3, 0))
    }
}
