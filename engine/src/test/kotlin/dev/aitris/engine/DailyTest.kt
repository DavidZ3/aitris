package dev.stackfall.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** 29 and 30 December 2026 as epoch days, the seeds of their daily games. */
private const val DAY = 20816L
private const val NEXT_DAY = 20817L

/** Time between two pieces of the replayed script: at level 1 a piece falls two rows in it. */
private const val BETWEEN_PIECES_MS = 2000L

/** Enough pieces for well over ten lines. */
private const val PIECES = 60

/** Daily mode (ENGINE.md section 17): Marathon's rules, and a seed that is the day. */
class DailyTest {

    /** The first 14 pieces: the one in play and the 13 of a long preview. */
    private fun firstPieces(day: Long): String {
        val game = Game(GameConfig(seed = day, mode = GameMode.DAILY, previewSize = 13))
        val started = game.start().snapshot
        return (listOf(checkNotNull(started.active).type) + started.next).joinToString("") { it.name }
    }

    /** The orders are worked out by hand from ENGINE.md section 7. */
    @Test
    fun aDayHasOnePieceOrderAndTheNextDayHasAnother() {
        assertEquals("ZTSIJOLITSJLOZ", firstPieces(DAY))
        assertEquals("ZTSIJOLITSJLOZ", firstPieces(DAY))
        assertEquals("OSJLIZTOLITSJZ", firstPieces(NEXT_DAY))
    }

    /** The keys that bring the active piece to the best place a one piece search finds. */
    private fun bestKeys(game: Game): List<Input> {
        val candidates = (0..3).flatMap { turns ->
            (-5..5).map { dx ->
                val shift = if (dx < 0) moveLeft else moveRight
                List(turns) { Input.RotateCw } + List(kotlin.math.abs(dx)) { shift }.flatten() + Input.HardDrop
            }
        }
        val saved = game.save()
        return candidates.maxBy { keys ->
            val trial = Game.restore(saved).also { it.resume() }
            worth(trial.tick(0, keys).snapshot)
        }
    }

    /** More lines are better; holes, height and unevenness are worse. */
    private fun worth(snapshot: GameSnapshot): Int {
        val heights = (0 until Board.WIDTH).map { x ->
            (Board.HEIGHT - 1 downTo 0).firstOrNull { snapshot.board[x, it] != null }?.plus(1) ?: 0
        }
        val holes = heights.withIndex().sumOf { (x, height) -> (0 until height).count { snapshot.board[x, it] == null } }
        val bumps = heights.zipWithNext().sumOf { (a, b) -> kotlin.math.abs(a - b) }
        val over = if (snapshot.status == GameStatus.GAME_OVER) -1_000_000 else 0
        return over + snapshot.lines * 76 - heights.sum() * 51 - holes * 36 - bumps * 18
    }

    @Test
    fun aDailyGamePlaysExactlyLikeAMarathonAlsoPastTheFirstLevel() {
        val marathon = Game(GameConfig(seed = DAY, mode = GameMode.MARATHON))
        val daily = Game(GameConfig(seed = DAY, mode = GameMode.DAILY))
        assertSame(marathon.start(), daily.start())

        var pieces = 0
        while (pieces++ < PIECES && marathon.status == GameStatus.PLAYING) {
            val keys = bestKeys(marathon)
            // Falls first, so that a difference in gravity shows.
            assertSame(marathon.tick(BETWEEN_PIECES_MS / 10), daily.tick(BETWEEN_PIECES_MS / 10))
            assertSame(marathon.tick(0, keys), daily.tick(0, keys))
        }

        val last = daily.snapshot()
        assertTrue(last.lines > 10, "only ${last.lines} lines")
        assertTrue(last.level > 1, "level ${last.level}")
        assertSame(marathon.tick(BETWEEN_PIECES_MS), daily.tick(BETWEEN_PIECES_MS))
    }

    private fun assertSame(marathon: TickResult, daily: TickResult) {
        assertEquals(marathon.events, daily.events)
        assertEquals(GameMode.DAILY, daily.snapshot.mode)
        assertEquals(marathon.snapshot, daily.snapshot.copy(mode = GameMode.MARATHON))
        assertNotEquals(marathon.snapshot, daily.snapshot)
    }
}
