package dev.aitris.engine

/** A seed-42 game on [board], not started. */
fun newGame(board: Board = Board.empty()): Game = Game(GameConfig(seed = 42), board)

/** A seed-42 game on [board], started. */
fun startedGame(board: Board = Board.empty()): Game = Game(GameConfig(seed = 42), board).also { it.start() }

/** Runs [ms] single millisecond ticks and returns the milliseconds (1-based) at which a Moved event occurred. */
fun movedAt(game: Game, ms: Int): List<Int> {
    val at = mutableListOf<Int>()
    for (t in 1..ms) {
        if (game.tick(1).events.contains(GameEvent.Moved)) at += t
    }
    return at
}

/**
 * A PLAYING game restored from a fresh seed-42 game with the given board text and state changes. Used where a
 * test needs a particular queue or line count; the piece randomizer state stays the seed-42 state.
 */
fun restoredGame(
    text: String,
    preview: List<PieceType>? = null,
    lines: Int = 0,
    level: Int = 1,
    combo: Int = -1,
    backToBack: Boolean = false,
): Game {
    val fresh = Game(GameConfig(seed = 42))
    fresh.start()
    val base = fresh.save()
    val saved = base.copy(
        boardText = text,
        preview = preview ?: base.preview,
        lines = lines,
        level = level,
        combo = combo,
        backToBack = backToBack,
    )
    return Game.restore(saved).also { it.resume() }
}

/**
 * Board with rows 18 to 21 full but for column 0, so a new piece fits at none of its three positions. Used by GameCoreTest,
 * SaveRestoreTest and ZenTest.
 */
fun blockedSpawnBoard(): Board =
    Board.fromText((List(4) { ".#########" } + List(18) { ".........." }).joinToString("\n"))

/** [count] rows that lack only column 9, so the upright I clears exactly that many. */
fun rowsOpenOnTheRight(count: Int): List<String> = List(count) { "#########." }

/**
 * A flat I resting above the visible area, in the gap of row 20: dropping it locks out on a full row and
 * clears one line. Used by GameStatsTest and SprintTest.
 */
fun aboutToLockOutOnFullRow(config: GameConfig): Game {
    val start = Game(config)
    start.start()
    start.pause()
    val rows = List(19) { ".........." } + "###....###" + "###.#.####" + List(19) { ".........." }
    val saved = start.save().copy(
        boardText = rows.joinToString("\n"),
        active = ActivePiece(PieceType.I, Rotation.SPAWN, 3, 18),
        lowestY = 18,
    )
    return Game.restore(saved).also { it.resume() }
}

/**
 * A floor whose hard-dropped I covers the O at its spawn position, with a block at row 20 that covers the two
 * positions above it. The block is clear of the I as it spawns. Used by GameInputTest.
 */
fun blockOutAfterDropBoard(): Board =
    Board.fromText((listOf("....#.....") + List(2) { ".........." } + List(18) { "...####..." }).joinToString("\n"))

/** Input pair that presses and releases the right move key (one column right). */
val moveRight = listOf(Input.MoveRightPressed, Input.MoveRightReleased)

/** Input pair that presses and releases the left move key (one column left). */
val moveLeft = listOf(Input.MoveLeftPressed, Input.MoveLeftReleased)

/**
 * Turns the I piece upright, carries it to column 9 and drops it. Used by GameStatsTest, SprintTest,
 * SaveRestoreTest and ZenTest.
 */
val quadKeys = listOf(Input.RotateCw) + List(4) { moveRight }.flatten() + Input.HardDrop

/**
 * Two rows that the O piece completes, on top of the four rows of [rowsOpenOnTheRight]. Used by GameStatsTest
 * and SprintTest.
 */
fun doubleThenQuadBoard(): Board =
    Board.fromText((List(2) { "####..####" } + rowsOpenOnTheRight(4)).joinToString("\n"))

/**
 * The bottom four rows lack only column 9; after they are cleared, three rows of two blocks cover the O's three positions.
 * Used by GameStatsTest, SprintTest and ZenTest.
 */
fun quadThenBlockOutBoard(): Board =
    Board.fromText((List(3) { "....##...." } + List(18) { ".........." } + rowsOpenOnTheRight(4)).joinToString("\n"))
