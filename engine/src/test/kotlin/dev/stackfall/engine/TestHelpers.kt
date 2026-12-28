package dev.stackfall.engine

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

/** Board with rows 18 and 19 full but for column 0, so a new piece cannot spawn. Used by GameCoreTest and ZenTest. */
fun blockedSpawnBoard(): Board =
    Board.fromText((List(2) { ".#########" } + List(18) { ".........." }).joinToString("\n"))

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
