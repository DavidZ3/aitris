package dev.aitris.engine

/**
 * One game of AiTris: the lifecycle, 1 ms simulation, gravity, locking, line clears and
 * spawning. See ENGINE.md section 14.
 *
 * @param initialBoard the starting well; exists so tests can set up a board.
 */
class Game(val config: GameConfig, initialBoard: Board = Board.empty()) {

    private var gameStatus = GameStatus.READY
    private var board = initialBoard
    private var active: ActivePiece? = null
    private var randomizer = BagRandomizer(config.seed)
    private var queue = PieceQueue(randomizer, config.previewSize)
    private val holdSlot = HoldSlot()
    private val scoring = Scoring(
        config.startLevel,
        levelLocked = config.mode == GameMode.SPRINT || config.mode == GameMode.ZEN || config.mode == GameMode.CHEESE,
    )
    private var junk = if (config.mode == GameMode.CHEESE) JunkSupply(config.cheeseGoal, config.seed) else null
    private val lockDelay = LockDelay(config.lockDelayMs, config.maxLockResets)
    private val autoShift = AutoShift(config.dasMs, config.arrMs)
    private var softDropHeld = false
    private var gravityAccumulator = 0.0
    private var lowestY = 0
    private var lastActionWasRotation = false
    private var lastKickIndex = 0
    private var elapsedMs = 0L
    private var stats = GameStats()
    private var gameOverReason: GameOverReason? = null
    private val events = mutableListOf<GameEvent>()

    /** Current lifecycle state. */
    val status: GameStatus
        get() = gameStatus

    /** A fresh snapshot of the current state. */
    fun snapshot(): GameSnapshot {
        val piece = active
        return GameSnapshot(
            status = gameStatus,
            board = board,
            active = piece,
            ghost = piece?.let { board.ghostOf(it) },
            hold = holdSlot.held,
            holdAvailable = holdSlot.available,
            next = queue.preview,
            score = scoring.score,
            level = scoring.level,
            lines = scoring.lines,
            combo = scoring.combo,
            backToBack = scoring.backToBackActive,
            elapsedMs = elapsedMs,
            stats = stats,
            mode = config.mode,
            gameOverReason = gameOverReason,
            linesLeft = linesLeft(),
        )
    }

    /** [GameSnapshot.linesLeft]: a Sprint counts every line toward its goal, a CHEESE game only the junk rows. */
    private fun linesLeft(): Int? =
        if (config.mode == GameMode.SPRINT) maxOf(0, config.sprintGoal - scoring.lines) else junk?.linesLeft

    /**
     * Captures the complete state of a PLAYING or PAUSED game as plain data. Rebuild it with [restore].
     *
     * @throws IllegalStateException if the game is READY or GAME_OVER.
     */
    fun save(): SavedGame {
        check(gameStatus == GameStatus.PLAYING || gameStatus == GameStatus.PAUSED) {
            "save() requires PLAYING or PAUSED, was $gameStatus"
        }
        return SavedGame(
            config = config,
            boardText = board.toText(rows = Board.HEIGHT),
            active = active,
            hold = holdSlot.held,
            holdAvailable = holdSlot.available,
            preview = queue.preview,
            bagRemaining = randomizer.remaining,
            rngState = randomizer.rngState,
            score = scoring.score,
            lines = scoring.lines,
            level = scoring.level,
            combo = scoring.combo,
            backToBack = scoring.backToBackActive,
            elapsedMs = elapsedMs,
            gravityAccumulator = gravityAccumulator,
            lowestY = lowestY,
            lockTimerMs = lockDelay.timerMs,
            lockResets = lockDelay.resets,
            lastActionWasRotation = lastActionWasRotation,
            lastKickIndex = lastKickIndex,
            stats = stats,
            junk = junk?.state(),
        )
    }

    /**
     * Moves from READY to PLAYING and spawns the first piece, in a CHEESE game on top of the first junk rows.
     *
     * @throws IllegalStateException if the game is not READY.
     */
    fun start(): TickResult {
        check(gameStatus == GameStatus.READY) { "start() requires READY, was $gameStatus" }
        events.clear()
        gameStatus = GameStatus.PLAYING
        addJunk(clearedLines = false)
        spawnNext(queue.take())
        return TickResult(snapshot(), events.toList())
    }

    /**
     * Moves from PLAYING to PAUSED and releases every held input: both auto-shift directions and soft
     * drop (ENGINE.md 14). Does nothing in other states.
     */
    fun pause() {
        if (gameStatus != GameStatus.PLAYING) return
        autoShift.release(Direction.LEFT)
        autoShift.release(Direction.RIGHT)
        if (softDropHeld) setSoftDrop(held = false)
        gameStatus = GameStatus.PAUSED
    }

    /** Moves from PAUSED to PLAYING. Does nothing in other states. */
    fun resume() {
        if (gameStatus == GameStatus.PAUSED) gameStatus = GameStatus.PLAYING
    }

    /**
     * Applies [inputs] in order, then advances the game by [dtMs] milliseconds, simulated in 1 ms
     * steps (ENGINE.md 14.1). Inputs are dropped when the game is not PLAYING.
     *
     * @throws IllegalArgumentException if [dtMs] is negative.
     */
    fun tick(dtMs: Long, inputs: List<Input> = emptyList()): TickResult {
        require(dtMs >= 0) { "dtMs must be >= 0, was $dtMs" }
        events.clear()
        if (gameStatus != GameStatus.PLAYING) return TickResult(snapshot(), emptyList())
        for (input in inputs) {
            if (gameStatus != GameStatus.PLAYING) break
            applyInput(input)
        }
        for (ms in 0L until dtMs) {
            if (gameStatus != GameStatus.PLAYING) break
            step()
        }
        return TickResult(snapshot(), events.toList())
    }

    /** Applies one player input (ENGINE.md 14.3). */
    private fun applyInput(input: Input) {
        when (input) {
            Input.MoveLeftPressed -> applyShift(autoShift.press(Direction.LEFT))
            Input.MoveRightPressed -> applyShift(autoShift.press(Direction.RIGHT))
            Input.MoveLeftReleased -> autoShift.release(Direction.LEFT)
            Input.MoveRightReleased -> autoShift.release(Direction.RIGHT)
            Input.SoftDropPressed -> setSoftDrop(held = true)
            Input.SoftDropReleased -> if (softDropHeld) setSoftDrop(held = false)
            Input.RotateCw -> rotateActive(clockwise = true)
            Input.RotateCcw -> rotateActive(clockwise = false)
            Input.HardDrop -> hardDrop()
            Input.Hold -> hold()
        }
    }

    private fun setSoftDrop(held: Boolean) {
        softDropHeld = held
        gravityAccumulator = 0.0
    }

    /** Rotates the active piece if a wall-kick offset fits (ENGINE.md 9 and 14.3). */
    private fun rotateActive(clockwise: Boolean) {
        val piece = piece()
        val wasGrounded = board.isGrounded(piece)
        val (rotated, kickIndex) = Rotator.rotateWithKick(board, piece, clockwise) ?: return
        active = rotated
        lastActionWasRotation = true
        lastKickIndex = kickIndex
        lockDelay.onSuccessfulMoveOrRotate(wasGrounded)
        events += GameEvent.Rotated
        onRowReached(rotated.y)
    }

    /** Drops the active piece to the floor, scores it, and locks it (ENGINE.md 14.3). */
    private fun hardDrop() {
        val piece = piece()
        val distance = board.dropDistance(piece)
        active = piece.moved(0, -distance)
        if (distance > 0) lastActionWasRotation = false
        scoring.onHardDrop(distance)
        events += GameEvent.HardDropped(distance)
        lockActive()
    }

    /** Swaps the active piece with the hold slot if a hold is available (ENGINE.md 13 and 14.3). */
    private fun hold() {
        val current = piece()
        val outcome = holdSlot.hold(current.type) ?: return
        events += GameEvent.Held(current.type)
        spawnNext(outcome.previouslyHeld ?: queue.take())
    }

    /** Records that the active piece reached row [y], resetting lock delay when it is a new low. */
    private fun onRowReached(y: Int) {
        if (y < lowestY) {
            lowestY = y
            lockDelay.onReachedNewLowestRow()
        }
    }

    /** One 1 ms simulation step (ENGINE.md 14.2). */
    private fun step() {
        autoShift.step()?.let { applyShift(it) }
        applyGravity()
        if (lockDelay.step(board.isGrounded(piece()), 1)) lockActive()
        elapsedMs += 1
    }

    private fun applyGravity() {
        val interval = Gravity.msPerRow(scoring.level) / (if (softDropHeld) config.softDropFactor else 1)
        gravityAccumulator += 1.0
        while (gravityAccumulator >= interval) {
            val piece = piece()
            if (board.isGrounded(piece)) {
                gravityAccumulator = 0.0
                break
            }
            val moved = piece.moved(0, -1)
            active = moved
            lastActionWasRotation = false
            gravityAccumulator -= interval
            if (softDropHeld) scoring.onSoftDropRow()
            onRowReached(moved.y)
        }
    }

    /** Moves the active piece one column if the target cells are free (ENGINE.md 14.3). */
    private fun tryMove(dx: Int): Boolean {
        val piece = piece()
        val wasGrounded = board.isGrounded(piece)
        val moved = piece.moved(dx, 0)
        if (!board.canPlace(moved)) return false
        active = moved
        lastActionWasRotation = false
        lockDelay.onSuccessfulMoveOrRotate(wasGrounded)
        events += GameEvent.Moved
        return true
    }

    /** Applies one auto-shift request, sliding all the way to the wall when [Shift.toWall] is set. */
    private fun applyShift(shift: Shift) {
        val dx = if (shift.direction == Direction.LEFT) -1 else 1
        if (!shift.toWall) {
            tryMove(dx)
            return
        }
        val wasGrounded = board.isGrounded(piece())
        var current = piece()
        var moved = false
        while (board.canPlace(current.moved(dx, 0))) {
            current = current.moved(dx, 0)
            moved = true
        }
        if (!moved) return
        active = current
        lastActionWasRotation = false
        lockDelay.onSuccessfulMoveOrRotate(wasGrounded)
        events += GameEvent.Moved
    }

    /**
     * Locks the active piece, clears full rows, scores, and spawns the next piece (ENGINE.md 14.4). A
     * soft drop ends with its piece: the next one falls at normal speed until soft drop is pressed again. A
     * lock that reaches the goal of the mode ends the game instead, even if it would also top out. A Zen lock-out
     * clears the board, with the locked piece on it, and no line is cleared or scored. In a CHEESE game junk
     * comes in between the clear and the next piece.
     */
    private fun lockActive() {
        val piece = piece()
        val tSpin = TSpinDetector.detect(board, piece, lastActionWasRotation, lastKickIndex)
        board = board.lock(piece)
        softDropHeld = false
        events += GameEvent.PieceLocked(piece.type, piece.cells())
        stats = stats.copy(pieces = stats.pieces + 1)
        val rows = board.fullRows()
        val junkRows = rows.count { board.isJunkRow(it) }
        val towardGoal = if (junk == null) rows.size else junkRows
        val goalReached = linesLeft()?.let { towardGoal >= it } ?: false
        if (!goalReached && Spawner.isLockOut(piece.cells())) {
            if (config.mode != GameMode.ZEN) {
                gameOver(GameOverReason.LOCK_OUT)
                return
            }
            resetBoard()
            holdSlot.onPieceLocked()
            spawnNext(queue.take())
            return
        }
        if (tSpin != TSpinKind.NONE) events += GameEvent.TSpin(tSpin, rows.size)
        if (rows.isNotEmpty()) board = board.clearRows(rows)
        val fullClear = rows.isNotEmpty() && board.isEmpty()
        val lockScore = scoring.onLock(rows.size, tSpin, fullClear)
        stats = stats.withClear(rows.size)
        junk?.onCleared(junkRows)
        if (rows.isNotEmpty()) {
            events += GameEvent.LinesCleared(rows, lockScore.points, lockScore.combo, lockScore.backToBack)
        }
        if (fullClear) events += GameEvent.FullClear
        if (lockScore.levelUp) events += GameEvent.LevelUp(scoring.level)
        holdSlot.onPieceLocked()
        if (goalReached) {
            gameOver(GameOverReason.GOAL_REACHED)
            return
        }
        addJunk(clearedLines = rows.isNotEmpty())
        spawnNext(queue.take())
    }

    /** Lets the junk rows of a CHEESE game that are due come in from below (ENGINE.md section 17). */
    private fun addJunk(clearedLines: Boolean) {
        val holes = junk?.refill(board, clearedLines) ?: return
        if (holes.isEmpty()) return
        board = board.withJunkBelow(holes)
        events += GameEvent.JunkAdded(holes.size)
    }

    /**
     * Spawns [type] at its spawn position, or up to two rows higher if it does not fit there (ENGINE.md 14.4).
     * If it fits at none of these, the game ends, except a Zen game, which clears the board and spawns it at its
     * spawn position.
     */
    private fun spawnNext(type: PieceType) {
        var piece = Spawner.spawnOn(board, type)
        if (piece == null) {
            if (config.mode != GameMode.ZEN) {
                gameOver(GameOverReason.BLOCK_OUT)
                return
            }
            resetBoard()
            piece = Spawner.spawn(type)
        }
        active = piece
        lowestY = piece.y
        lastActionWasRotation = false
        lastKickIndex = 0
        gravityAccumulator = 0.0
        lockDelay.onNewPiece()
        events += GameEvent.Spawned(type)
    }

    /** Empties the well of a Zen game that would have topped out (ENGINE.md section 17). */
    private fun resetBoard() {
        board = Board.empty()
        scoring.endCombo()
        events += GameEvent.BoardReset
    }

    private fun gameOver(reason: GameOverReason) {
        gameStatus = GameStatus.GAME_OVER
        gameOverReason = reason
        active = null
        events += GameEvent.GameOver(reason)
    }

    /** The active piece. Only called while PLAYING, when a piece is always in play. */
    private fun piece(): ActivePiece = checkNotNull(active) { "no active piece" }

    companion object {
        private const val MAX_RESTORED_PREVIEW_SIZE = 100
        private const val MAX_RESTORED_KICK_INDEX = 4

        /**
         * Rebuilds a PAUSED game from [saved]. Soft drop and auto-shift start released, so nothing is held.
         * Continuing from here gives the same snapshots and events as the game that was saved.
         *
         * @throws IllegalArgumentException if [saved] is inconsistent (ENGINE.md section 15).
         */
        fun restore(saved: SavedGame): Game {
            requireValidConfig(saved.config)
            val game = Game(saved.config, Board.fromText(saved.boardText))
            requireConsistent(saved, game.board)
            game.randomizer = BagRandomizer.restore(saved.rngState, saved.bagRemaining)
            game.queue = PieceQueue.restore(game.randomizer, saved.preview)
            game.holdSlot.restore(saved.hold, saved.holdAvailable)
            game.scoring.restore(saved.score, saved.lines, saved.level, saved.combo, saved.backToBack)
            game.lockDelay.restore(saved.lockTimerMs, saved.lockResets)
            game.active = saved.active
            game.gravityAccumulator = saved.gravityAccumulator
            game.lowestY = saved.lowestY
            game.lastActionWasRotation = saved.lastActionWasRotation
            game.lastKickIndex = saved.lastKickIndex
            game.elapsedMs = saved.elapsedMs
            game.stats = saved.stats
            game.junk = saved.junk?.let { JunkSupply(saved.config.cheeseGoal, it) }
            game.gameStatus = GameStatus.PAUSED
            return game
        }

        /** Checked before a [Game] is built, because building one allocates [GameConfig.previewSize] pieces. */
        private fun requireValidConfig(config: GameConfig) {
            require(config.previewSize in 1..MAX_RESTORED_PREVIEW_SIZE) {
                "previewSize must be in 1..$MAX_RESTORED_PREVIEW_SIZE, was ${config.previewSize}"
            }
            require(config.startLevel >= 1) { "startLevel must be at least 1, was ${config.startLevel}" }
        }

        /** Rejects a [saved] game that the first tick after a restore could not survive. */
        private fun requireConsistent(saved: SavedGame, board: Board) {
            val piece = requireNotNull(saved.active) { "a restored game needs an active piece" }
            require(board.canPlace(piece)) { "active piece does not fit on the board: $piece" }
            require(board.fullRows().isEmpty()) { "board must not have full rows, has ${board.fullRows()}" }
            require(saved.level >= 1) { "level must be at least 1, was ${saved.level}" }
            require(saved.lines >= 0) { "lines must not be negative, was ${saved.lines}" }
            require(saved.score >= 0) { "score must not be negative, was ${saved.score}" }
            require(saved.combo >= -1) { "combo must be at least -1, was ${saved.combo}" }
            require(saved.lockResets >= 0) { "lockResets must not be negative, was ${saved.lockResets}" }
            require(saved.lockTimerMs in 0..saved.config.lockDelayMs) {
                "lockTimerMs must be in 0..${saved.config.lockDelayMs}, was ${saved.lockTimerMs}"
            }
            require(saved.gravityAccumulator.isFinite() && saved.gravityAccumulator >= 0.0) {
                "gravityAccumulator must be a finite number of at least 0, was ${saved.gravityAccumulator}"
            }
            require(saved.elapsedMs >= 0) { "elapsedMs must not be negative, was ${saved.elapsedMs}" }
            with(saved.stats) {
                require(pieces >= 0 && singles >= 0 && doubles >= 0 && triples >= 0 && quads >= 0) {
                    "stats counters must not be negative, was ${saved.stats}"
                }
            }
            requireConsistentJunk(saved, board)
            require(saved.lastKickIndex in 0..MAX_RESTORED_KICK_INDEX) {
                "lastKickIndex must be in 0..$MAX_RESTORED_KICK_INDEX, was ${saved.lastKickIndex}"
            }
        }

        private fun requireConsistentJunk(saved: SavedGame, board: Board) {
            require((saved.junk != null) == (saved.config.mode == GameMode.CHEESE)) {
                "junk belongs to a CHEESE game and to no other, was ${saved.junk} in ${saved.config.mode}"
            }
            val cleared = saved.junk?.cleared
            if (cleared == null) {
                require(board.junkRowCount() == 0) { "junk cells belong on the board of a CHEESE game only" }
                return
            }
            val goal = saved.config.cheeseGoal
            require(cleared in 0 until goal) { "junk.cleared must be in 0 until $goal, was $cleared" }
            require(board.junkRowCount() <= goal - cleared) {
                "the board must not have more junk rows than are left, has ${board.junkRowCount()} of ${goal - cleared}"
            }
        }
    }
}
