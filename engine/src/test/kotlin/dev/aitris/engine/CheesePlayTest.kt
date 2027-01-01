package dev.aitris.engine

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Most pieces a game of this test may take; a game that plays on for ever fails instead of hanging. */
private const val MAX_PIECES = 2000

/** Whole games of CHEESE: what ENGINE.md section 17 says about the junk holds after every lock. */
class CheesePlayTest {

    /**
     * Plays one piece after another and checks the junk after each lock against its own count, which comes
     * only from the events and the text of the board. [cleared] of [goal] junk rows are cleared at [start].
     */
    private class Referee(private val goal: Int, start: GameSnapshot, cleared: Int, private val where: String) {
        var cleared = cleared
            private set
        private var board = start.board
        private var added = cleared + junkHeights(board).size

        /** How often each kind of lock occurred. */
        var clears = 0
            private set
        var clearsWithoutJunk = 0
            private set
        var refillsAfterAClear = 0
            private set
        var refillsWithoutAClear = 0
            private set

        init {
            checkBoard(start)
        }

        /** Takes the [result] of a tick in which one piece locked, or none because the held one did not fit. */
        fun onDrop(result: TickResult) {
            val locked = result.events.filterIsInstance<GameEvent.PieceLocked>().singleOrNull()
            if (locked == null) {
                assertEquals(listOf(GameEvent.GameOver(GameOverReason.BLOCK_OUT)), result.events.drop(1), where)
                return
            }
            val before = board.lock(pieceAt(locked))
            val junkBefore = junkHeights(before).size
            val reason = result.snapshot.gameOverReason
            board = result.snapshot.board
            if (reason == GameOverReason.LOCK_OUT) return

            val rows = result.events.filterIsInstance<GameEvent.LinesCleared>().singleOrNull()?.rows.orEmpty()
            val clearedJunk = rows.count { it in junkHeights(before) }
            assertTrue(clearedJunk <= 1, "two junk rows at once, $where")
            cleared += clearedJunk
            val came = takeJunk(result.events)
            val left = goal - cleared
            val expected = if (rows.isEmpty()) minOf(9, left) else maxOf(junkBefore - clearedJunk, minOf(4, left))
            assertEquals(expected, junkHeights(board).size, "junk rows after a lock that cleared $rows, $where")

            if (rows.isNotEmpty()) clears++
            if (rows.isNotEmpty() && clearedJunk == 0) clearsWithoutJunk++
            if (came > 0 && rows.isNotEmpty()) refillsAfterAClear++
            if (came > 0 && rows.isEmpty()) refillsWithoutAClear++
            checkBoard(result.snapshot)
            assertEquals(left == 0, reason == GameOverReason.GOAL_REACHED, "the goal ends the game, $where")
        }

        private fun takeJunk(events: List<GameEvent>): Int {
            val came = events.filterIsInstance<GameEvent.JunkAdded>()
            assertTrue(came.size <= 1 && came.all { it.rows > 0 }, "$came, $where")
            return came.sumOf { it.rows }.also { added += it }
        }

        private fun checkBoard(snapshot: GameSnapshot) {
            val heights = junkHeights(snapshot.board)
            assertEquals(heights.indices.toList(), heights, "junk lies at the bottom, $where")
            assertEquals(added, cleared + heights.size, "every row that came in is cleared or on the board, $where")
            assertTrue(added <= goal, "$added rows came in, $where")
            assertEquals(goal - cleared, snapshot.linesLeft, where)
            val rows = snapshot.board.toText(rows = Board.HEIGHT).lines().takeLast(heights.size)
            val holes = rows.map { row ->
                assertEquals("X".repeat(9), row.replace(".", ""), "one hole in $row, $where")
                row.indexOf('.')
            }
            assertTrue(holes.zipWithNext().none { (a, b) -> a == b }, "holes $holes, $where")
        }

        private fun junkHeights(board: Board): List<Int> =
            board.toText(rows = Board.HEIGHT).lines().asReversed().withIndex().filter { 'X' in it.value }.map { it.index }

        /** The piece of [locked], found by its cells. */
        private fun pieceAt(locked: GameEvent.PieceLocked): ActivePiece =
            Rotation.entries.map { rotation ->
                val first = locked.type.cells(rotation).first()
                ActivePiece(locked.type, rotation, locked.cells.first().x - first.x, locked.cells.first().y - first.y)
            }.first { it.cells() == locked.cells }
    }

    /** Every way to hold, turn, move and drop a piece that the player below considers. */
    private val drops: List<List<Input>> = listOf(emptyList(), listOf(Input.Hold)).flatMap { hold ->
        (0..3).flatMap { turns ->
            (-5..5).map { dx ->
                val shift = if (dx < 0) moveLeft else moveRight
                hold + List(turns) { Input.RotateCw } + List(abs(dx)) { shift }.flatten() + Input.HardDrop
            }
        }
    }

    /** The keys that a player who looks at no other piece than this one and the held one would press. */
    private fun bestDrop(game: Game, choices: List<List<Input>> = drops): List<Input> {
        val saved = game.save()
        return choices.maxBy { keys -> worth(Game.restore(saved).also { it.resume() }.tick(0, keys)) }
    }

    /**
     * How good a drop was, by the weights of Pierre Dellacherie's player: a low piece and cleared lines are
     * good; changes between filled and free along rows and columns, covered cells and wells are bad.
     */
    private fun worth(result: TickResult): Int {
        if (result.snapshot.gameOverReason == GameOverReason.GOAL_REACHED) return Int.MAX_VALUE
        if (result.snapshot.status == GameStatus.GAME_OVER) return Int.MIN_VALUE
        val board = result.snapshot.board
        fun filled(x: Int, y: Int) = !board.isFree(x, y)
        var changesInRows = 0
        var changesInColumns = 0
        var covered = 0
        var wells = 0
        val top = (0 until Board.HEIGHT).count { y -> (0 until Board.WIDTH).any { filled(it, y) } }
        for (y in 0 until top) for (x in 0..Board.WIDTH) if (filled(x - 1, y) != filled(x, y)) changesInRows++
        for (x in 0 until Board.WIDTH) {
            var underRoof = false
            var depth = 0
            for (y in top downTo 0) {
                if (filled(x, y) != filled(x, y - 1)) changesInColumns++
                if (filled(x, y)) {
                    underRoof = true
                    depth = 0
                } else {
                    if (underRoof) covered++
                    if (filled(x - 1, y) && filled(x + 1, y)) wells += ++depth else depth = 0
                }
            }
        }
        val landed = result.events.filterIsInstance<GameEvent.PieceLocked>().single().cells.sumOf { it.y }
        val lines = result.events.filterIsInstance<GameEvent.LinesCleared>().sumOf { it.rows.size }
        return lines * 34 - landed * 45 / 4 - changesInRows * 32 - changesInColumns * 93 - covered * 79 - wells * 34
    }

    /** Plays a new game to its end with [keys], under a referee. Returns the last snapshot and the referee. */
    private fun play(config: GameConfig, keys: (Game) -> List<Input>): Pair<GameSnapshot, Referee> {
        val game = Game(config)
        val start = game.start()
        val rows = minOf(9, config.cheeseGoal)
        assertEquals(GameEvent.JunkAdded(rows), start.events.first())
        assertEquals(rows, start.snapshot.board.junkRowCount())
        return playOn(game, cleared = 0, keys)
    }

    /** As [play], for a game already in play with [cleared] junk rows cleared. */
    private fun playOn(game: Game, cleared: Int, keys: (Game) -> List<Input>): Pair<GameSnapshot, Referee> {
        val goal = game.config.cheeseGoal
        val where = "seed ${game.config.seed}, goal $goal"
        val referee = Referee(goal, game.snapshot(), cleared, where)
        repeat(MAX_PIECES) {
            referee.onDrop(game.tick(0, keys(game)))
            if (game.status == GameStatus.GAME_OVER) return game.snapshot() to referee
        }
        fail("no end after $MAX_PIECES pieces, $where")
    }

    private fun cheese(seed: Long, goal: Int = 100) = GameConfig(seed = seed, mode = GameMode.CHEESE, cheeseGoal = goal)

    @Test
    fun theRulesHoldInGamesPlayedAtRandom() {
        var clears = 0
        for (seed in 1L..500L) {
            val random = Rng(seed)
            val (end, referee) = play(cheese(seed)) { drops[random.nextInt(drops.size)] }
            assertEquals(GameStatus.GAME_OVER, end.status)
            clears += referee.clears
        }
        assertTrue(clears > 50, "only $clears clears")
    }

    @Test
    fun theRulesHoldInGamesPlayedWellWithSomeBlunders() {
        var goals = 0
        var topOuts = 0
        val referees = (1L..12L).map { seed ->
            val random = Rng(seed)
            val goal = listOf(3, 8, 9, 10, 25)[random.nextInt(5)]
            val (end, referee) = play(cheese(seed, goal)) { game ->
                if (random.nextInt(8) == 0) drops[random.nextInt(drops.size)] else bestDrop(game)
            }
            if (end.gameOverReason == GameOverReason.GOAL_REACHED) goals++ else topOuts++
            referee
        }
        // Each kind of lock that the rules tell apart has occurred.
        assertTrue(goals > 0 && topOuts > 0, "$goals goals, $topOuts top-outs")
        assertTrue(referees.sumOf { it.clearsWithoutJunk } > 0)
        assertTrue(referees.sumOf { it.refillsWithoutAClear } > 0)
    }

    /** From nine rows it takes six clears in a row until a clear brings new junk, so these games start with less. */
    @Test
    fun theRulesHoldInGamesThatGoOnFromLittleJunk() {
        val referees = (1L..25L).map { seed ->
            val random = Rng(seed)
            val onBoard = 1 + random.nextInt(4)
            val cleared = 15 - random.nextInt(8)
            val started = Game(cheese(seed, goal = 20)).also { it.start() }.save()
            val rows = started.boardText.lines()
            val saved = started.copy(
                // Only the lowest junk rows stay.
                boardText = (List(Board.HEIGHT - onBoard) { ".........." } + rows.takeLast(onBoard)).joinToString("\n"),
                junk = started.junk!!.copy(cleared = cleared),
            )
            playOn(Game.restore(saved).also { it.resume() }, cleared) { bestDrop(it) }.second
        }

        assertTrue(referees.sumOf { it.refillsAfterAClear } > 20, "${referees.sumOf { it.refillsAfterAClear }} refills after a clear")
    }

    @Test
    fun aGameOfAHundredEndsAtExactlyAHundred() {
        val (end, referee) = play(cheese(seed = 1)) { bestDrop(it) }

        assertEquals(GameOverReason.GOAL_REACHED, end.gameOverReason)
        assertEquals(100, referee.cleared)
        assertEquals(0, end.linesLeft)
        assertEquals(0, end.board.junkRowCount())
        assertTrue(end.lines >= 100)
        assertEquals(1, end.level)
        assertNull(end.active)
    }

    @Test
    fun theSameSeedAndKeysGiveTheSameGameAndThePiecesAreThoseOfTheSeed() {
        // Without hold, so that the pieces spawn in the order they are dealt.
        val withoutHold = drops.filter { Input.Hold !in it }
        val pieces = mutableListOf<PieceType>()
        val first = Game(cheese(seed = 3, goal = 30))
        val second = Game(cheese(seed = 3, goal = 30))
        var a = first.start()
        assertEquals(a, second.start())
        while (first.status == GameStatus.PLAYING && pieces.size < MAX_PIECES) {
            pieces += a.events.filterIsInstance<GameEvent.Spawned>().map { it.type }
            val keys = bestDrop(first, withoutHold)
            a = first.tick(0, keys)
            assertEquals(a, second.tick(0, keys))
        }

        val bag = BagRandomizer(3)
        assertTrue(pieces.size > 30)
        assertEquals(List(pieces.size) { bag.next() }, pieces)
    }

    @Test
    fun aGameSavedAndRestoredAfterEveryStepIsTheGamePlayedOn() {
        for (seed in listOf(1L, 2L)) {
            val original = Game(cheese(seed, goal = 30))
            original.start()
            var restored = Game.restore(original.save()).also { it.resume() }
            var steps = 0
            while (original.status == GameStatus.PLAYING && steps++ < MAX_PIECES) {
                for (inputs in listOf(emptyList(), bestDrop(original))) {
                    val expected = original.tick(7, inputs)
                    assertEquals(expected, restored.tick(7, inputs), "seed $seed, step $steps")
                    if (original.status != GameStatus.PLAYING) break
                    val saved = restored.save()
                    assertEquals(original.save(), saved)
                    restored = Game.restore(saved).also { it.resume() }
                }
            }
            assertEquals(GameOverReason.GOAL_REACHED, restored.snapshot().gameOverReason, "seed $seed")
        }
    }
}
