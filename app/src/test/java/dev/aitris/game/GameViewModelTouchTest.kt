package dev.aitris.game

import dev.aitris.MainDispatcherRule
import dev.aitris.data.GameOverSummary
import dev.aitris.data.GameRecords
import dev.aitris.data.NoGameRecords
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Board
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.input.FingerGestures
import dev.aitris.input.GestureController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule

/**
 * How the drops of a touch reach the game (APP.md section 3, "Drops of a touch"). A seed-42 game: an I, an
 * O, then a J. Left alone the I locks at 19499 ms (ENGINE.md 14.5), and the O spawns at y 18.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModelTouchTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private var vm = GameViewModel(configFactory = { GameConfig(seed = 42) })
    private var nowMs = 0L

    private val snapshot: GameSnapshot get() = vm.state.value

    private fun start() {
        vm.start()
        vm.advanceFrame(0)
    }

    /** Runs [ms] of game time in frames of at most 100 ms, the longest the game takes. */
    private fun run(ms: Long) {
        var left = ms
        while (left > 0) {
            val frame = minOf(left, 100L)
            nowMs += frame
            left -= frame
            vm.advanceFrame(nowMs * 1_000_000)
        }
    }

    private fun send(vararg inputs: Input) = inputs.forEach { vm.onTouchInput(FINGER, it) }

    private fun sendSecond(vararg inputs: Input) = inputs.forEach { vm.onTouchInput(SECOND, it) }

    /** What a flick down gives (APP.md section 8). */
    private fun flick() = send(Input.SoftDropPressed, Input.SoftDropReleased, Input.HardDrop)

    private fun stepRight() = send(Input.MoveRightPressed, Input.MoveRightReleased)

    private fun stepLeft() = send(Input.MoveLeftPressed, Input.MoveLeftReleased)

    /** A finger slides the I by a column, and the I locks under it. The O is in play, the finger still down. */
    private fun slideAcrossTheLock() {
        start()
        run(AUTO_LOCK_MS - 600)
        vm.onTouchStart(FINGER)
        stepLeft()
        run(600)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(O_SPAWN, snapshot.active)
    }

    private fun touchAndFlick() {
        vm.onTouchStart(FINGER)
        flick()
    }

    /** Starts a game and lets the I fall and lock untouched. The frame that locks it is the last one. */
    private fun lockTheFirstPiece() {
        start()
        run(AUTO_LOCK_MS - 1)
        assertEquals(0, snapshot.stats.pieces)
        run(1)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(O_SPAWN, snapshot.active)
    }

    private fun piecesAfterAFlick(msAfterTheLock: Long): Int {
        lockTheFirstPiece()
        run(msAfterTheLock)
        touchAndFlick()
        run(1)
        return snapshot.stats.pieces
    }

    @Test
    fun aFlickAtOnceAfterAnAutomaticLockDoesNotDrop() = assertEquals(1, piecesAfterAFlick(0))

    @Test
    fun aFlick199MsAfterAnAutomaticLockDoesNotDrop() = assertEquals(1, piecesAfterAFlick(199))

    @Test
    fun aFlick200MsAfterAnAutomaticLockDrops() = assertEquals(2, piecesAfterAFlick(200))

    @Test
    fun aFlick201MsAfterAnAutomaticLockDrops() = assertEquals(2, piecesAfterAFlick(201))

    @Test
    fun anIgnoredFlickIsNotMadeUpForLater() {
        lockTheFirstPiece()
        touchAndFlick()
        run(400)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(O_SPAWN, snapshot.active)
    }

    @Test
    fun movesRotationAndHoldWorkRightAfterAnAutomaticLock() {
        lockTheFirstPiece()
        vm.onTouchStart(FINGER)
        send(Input.MoveLeftPressed, Input.MoveLeftReleased)
        run(1)
        assertEquals(O_SPAWN.moved(-1, 0), snapshot.active)

        vm.onTouchStart(FINGER)
        send(Input.Hold)
        run(1)
        assertEquals(PieceType.O, snapshot.hold)
        assertEquals(PieceType.J, snapshot.active?.type)

        vm.onTouchStart(FINGER)
        send(Input.RotateCw)
        run(1)
        assertEquals(Rotation.RIGHT, snapshot.active?.rotation)
    }

    @Test
    fun aHoldDoesNotEndTheTimeAfterAnAutomaticLock() {
        lockTheFirstPiece()
        vm.onTouchStart(FINGER)
        send(Input.Hold)
        run(199)
        touchAndFlick()
        run(1)
        assertEquals(1, snapshot.stats.pieces)
    }

    @Test
    fun theSecondFlickAfterAnAutomaticLockDrops() {
        lockTheFirstPiece()
        touchAndFlick()
        run(FRAME_MS)
        assertEquals(1, snapshot.stats.pieces)
        touchAndFlick()
        run(FRAME_MS)
        assertEquals(2, snapshot.stats.pieces)
    }

    @Test
    fun theFirstFlickAfterAPauseDrops() {
        lockTheFirstPiece()
        run(100)
        vm.pause()
        vm.resume()
        touchAndFlick()
        run(1)
        assertEquals(2, snapshot.stats.pieces)
    }

    /** `resume()` can come while the game is running, and then nothing was paused. */
    @Test
    fun aResumeOfARunningGameDoesNotEndTheTime() {
        lockTheFirstPiece()
        vm.resume()
        touchAndFlick()
        run(1)
        assertEquals(1, snapshot.stats.pieces)
    }

    @Test
    fun everyFlickOfAFastPlayerDrops() {
        start()
        repeat(4) {
            touchAndFlick()
            run(FRAME_MS)
            assertEquals(it + 1, snapshot.stats.pieces)
        }
    }

    @Test
    fun aFlickThatStartsBeforeTheFrameOfTheLastOneDrops() {
        start()
        touchAndFlick()
        vm.onTouchStart(FINGER)
        run(FRAME_MS)
        assertEquals(1, snapshot.stats.pieces)
        flick()
        run(FRAME_MS)
        assertEquals(2, snapshot.stats.pieces)
    }

    @Test
    fun aHardDropAfterTheTimeIsFollowedByTheNextAtOnce() {
        lockTheFirstPiece()
        run(200)
        touchAndFlick()
        run(FRAME_MS)
        touchAndFlick()
        run(FRAME_MS)
        assertEquals(3, snapshot.stats.pieces)
    }

    /** Lays a finger down, lets the piece lock under it, and pulls [msAfterTheLock]. */
    private fun pullOfARestingFinger(msAfterTheLock: Long) {
        start()
        run(AUTO_LOCK_MS - 1)
        vm.onTouchStart(FINGER)
        run(1)
        assertEquals(1, snapshot.stats.pieces)
        run(msAfterTheLock)
        send(Input.SoftDropPressed)
        run(100)
    }

    @Test
    fun aRestingFingerThatPulls199MsAfterTheLockDropsNothing() {
        pullOfARestingFinger(199)
        assertEquals(O_SPAWN, snapshot.active)
        send(Input.SoftDropReleased, Input.HardDrop)
        run(1)
        assertEquals(1, snapshot.stats.pieces)
    }

    /** The lift ends the slow drop, and the hard drop behind it does nothing: no row, no point, no lock. */
    @Test
    fun aRestingFingerThatPulls200MsAfterTheLockSlowDropsTheNewPieceUntilItLifts() {
        pullOfARestingFinger(200)
        assertEquals(O_SPAWN.moved(0, -2), snapshot.active)
        send(Input.SoftDropReleased, Input.HardDrop)
        run(999)
        assertEquals(O_SPAWN.moved(0, -2), snapshot.active)
        run(1)
        assertEquals(O_SPAWN.moved(0, -3), snapshot.active)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(2L, snapshot.score)
    }

    /** The new finger can even go down before the frame that applies the lift of the old one. */
    @Test
    fun theFlickAfterTheIgnoredOneOfARestingFingerDrops() {
        pullOfARestingFinger(200)
        send(Input.SoftDropReleased, Input.HardDrop)
        touchAndFlick()
        run(FRAME_MS)
        assertEquals(2, snapshot.stats.pieces)
    }

    /** A flick that began before the lock and lifts just after it is the one that is ignored, not the next. */
    @Test
    fun theFlickAfterTheIgnoredOneDropsWithinTheTimeToo() {
        pullOfARestingFinger(0)
        send(Input.SoftDropReleased, Input.HardDrop)
        run(FRAME_MS)
        assertEquals(1, snapshot.stats.pieces)
        touchAndFlick()
        run(FRAME_MS)
        assertEquals(2, snapshot.stats.pieces)
    }

    /** The lift of an ignored pull and the next finger can fall between two frames. */
    @Test
    fun aNewTouchDoesNotFreeTheDropWaitingBeforeIt() {
        pullOfARestingFinger(150)
        send(Input.SoftDropReleased, Input.HardDrop)
        vm.onTouchStart(FINGER)
        run(FRAME_MS)
        assertEquals(1, snapshot.stats.pieces)
        flick()
        run(FRAME_MS)
        assertEquals(2, snapshot.stats.pieces)
    }

    @Test
    fun aTouchFromBeforeALockStillMovesRotatesAndHoldsTheNextPiece() {
        start()
        run(AUTO_LOCK_MS - 1)
        vm.onTouchStart(FINGER)
        run(1)
        send(Input.MoveRightPressed, Input.MoveRightReleased)
        run(1)
        assertEquals(O_SPAWN.moved(1, 0), snapshot.active)
        send(Input.Hold, Input.RotateCw)
        run(1)
        assertEquals(PieceType.O, snapshot.hold)
        assertEquals(Rotation.RIGHT, snapshot.active?.rotation)
    }

    @Test
    fun aSlideAcrossALockThatStepsTheNewPieceMaySlowDropIt() {
        slideAcrossTheLock()
        stepRight()
        run(1)
        send(Input.SoftDropPressed)
        run(100)
        assertEquals(O_SPAWN.moved(1, -2), snapshot.active)
    }

    /** The step has not reached the game yet when the drop is queued behind it. */
    @Test
    fun aStepAndADropInTheSameFrameCountToo() {
        slideAcrossTheLock()
        stepRight()
        send(Input.SoftDropPressed)
        run(100)
        assertEquals(O_SPAWN.moved(1, -2), snapshot.active)
    }

    @Test
    fun aSlideAcrossALockWithoutAStepOfTheNewPieceDropsNothingAtFirst() {
        slideAcrossTheLock()
        send(Input.SoftDropPressed)
        run(300)
        assertEquals(O_SPAWN, snapshot.active)
    }

    @Test
    fun aStepAgainstANeighbourThatMovesNothingDropsNothingAtFirst() {
        restore(rowsBelowTheTop = List(2) { "...#..#..." })
        vm.onTouchStart(FINGER)
        run(1)
        assertEquals(O_SPAWN, snapshot.active)
        stepRight()
        stepLeft()
        send(Input.SoftDropPressed)
        run(300)
        assertEquals(O_SPAWN, snapshot.active)
    }

    @Test
    fun aStepAfterTheLockDoesNotShortenTheTimeWithoutHardDrops() {
        assertEquals(1, piecesAfterASlideStepAndFlick(199))
    }

    @Test
    fun aSlideAcrossALockMayHardDropTheNewPieceAfterTheTime() {
        assertEquals(2, piecesAfterASlideStepAndFlick(200))
    }

    private fun piecesAfterASlideStepAndFlick(msAfterTheLock: Long): Int {
        slideAcrossTheLock()
        run(50)
        stepRight()
        run(msAfterTheLock - 50)
        flick()
        run(1)
        return snapshot.stats.pieces
    }

    /** A real finger: right by two columns, the I locks, right by one more, then down and held. */
    @Test
    fun aFingerThatSlidesOverALockAndThenPullsDownDropsTheNewPiece() {
        val finger = GestureController(widthPx = 400f, cellWidthPx = 40f, density = 1f)
        fun feed(inputs: List<Input>) = inputs.forEach { vm.onTouchInput(FINGER, it) }
        start()
        run(AUTO_LOCK_MS - 600) // The I has not landed, so the steps do not restart its lock delay.
        vm.onTouchStart(FINGER)
        feed(finger.onDown(100f, 300f, 0))
        feed(finger.onMove(150f, 300f, 50))
        run(600)
        assertEquals(O_SPAWN, snapshot.active)

        feed(finger.onMove(180f, 300f, 650))
        run(50)
        assertEquals(O_SPAWN.moved(1, 0), snapshot.active)

        feed(finger.onMove(180f, 340f, 700))
        run(300)
        assertEquals(O_SPAWN.moved(1, -6), snapshot.active)
        feed(finger.onUp(180f, 340f, 1000))
        run(1)
        assertEquals(1, snapshot.stats.pieces)
    }

    /** A real finger, down at the lock, flicks half a second later. The same flick with a new touch drops. */
    @Test
    fun aFlickOfAFingerFromBeforeTheLockDoesNotHardDropAndTheNextOneDoes() {
        val finger = GestureController(widthPx = 400f, cellWidthPx = 40f, density = 1f)
        fun feed(inputs: List<Input>) = inputs.forEach { vm.onTouchInput(FINGER, it) }
        fun flickFrom(ms: Long) {
            for (i in 1..4) {
                feed(finger.onMove(100f, 300f + 25f * i, ms + FRAME_MS * i))
                run(FRAME_MS)
            }
            val lift = finger.onUp(100f, 400f, ms + FRAME_MS * 4 + 1)
            assertEquals(listOf(Input.SoftDropReleased, Input.HardDrop), lift)
            feed(lift)
            run(1)
        }
        start()
        run(AUTO_LOCK_MS - 1)
        vm.onTouchStart(FINGER)
        feed(finger.onDown(100f, 300f, 0))
        run(501)
        flickFrom(501)
        assertEquals(1, snapshot.stats.pieces)

        vm.onTouchStart(FINGER)
        feed(finger.onDown(100f, 300f, 600))
        flickFrom(600)
        assertEquals(2, snapshot.stats.pieces)
    }

    /** A real finger in a slow drop at the lock: going on down starts no other, nor does its lift. */
    @Test
    fun aFingerInASlowDropAtTheLockDropsNothingUntilItIsLifted() {
        val finger = GestureController(widthPx = 400f, cellWidthPx = 40f, density = 1f)
        fun feed(inputs: List<Input>) = inputs.forEach { vm.onTouchInput(FINGER, it) }
        start()
        run(AUTO_LOCK_MS - 100)
        vm.onTouchStart(FINGER)
        feed(finger.onDown(100f, 300f, 0))
        feed(finger.onMove(100f, 330f, 20))
        run(100)
        assertEquals(1, snapshot.stats.pieces)

        run(200) // From here on only the gesture holds a second slow drop back, not the guard.
        for (i in 1..3) {
            feed(finger.onMove(100f + 60f * i, 330f + 40f * i, 300L + 20 * i))
            run(20)
        }
        run(240)
        assertEquals(O_SPAWN, snapshot.active)
        feed(finger.onUp(280f, 450f, 600))
        run(1)
        assertEquals(O_SPAWN, snapshot.active)
        assertEquals(1, snapshot.stats.pieces)
    }

    /** The second finger is new, but its going down does not make the resting one new. */
    @Test
    fun aSecondFingerAfterTheLockHardDropsAndTheRestingOneStillDoesNot() {
        start()
        run(AUTO_LOCK_MS - 100)
        vm.onTouchStart(FINGER)
        run(100)
        assertEquals(1, snapshot.stats.pieces)

        run(300)
        vm.onTouchStart(SECOND)
        flick()
        run(1)
        assertEquals(1, snapshot.stats.pieces, "the resting finger")

        sendSecond(Input.SoftDropPressed, Input.SoftDropReleased, Input.HardDrop)
        run(1)
        assertEquals(2, snapshot.stats.pieces, "the second finger")
    }

    @Test
    fun aStepOfTheSecondFingerDoesNotLetTheRestingOneHardDrop() {
        start()
        run(AUTO_LOCK_MS - 100)
        vm.onTouchStart(FINGER)
        vm.onTouchStart(SECOND)
        run(400)
        sendSecond(Input.MoveLeftPressed, Input.MoveLeftReleased)
        flick()
        run(1)
        assertEquals(1, snapshot.stats.pieces, "the resting finger")

        sendSecond(Input.HardDrop)
        run(1)
        assertEquals(2, snapshot.stats.pieces, "the finger that moved the piece")
    }

    /** Two real fingers: B pulls the I down while A is in a slow drop of it, and the game sees one slow drop. */
    @Test
    fun aSlowDropGoesOverFromOneFingerToTheOther() {
        val fingers = FingerGestures(vm::onTouchInput)
        fun down(finger: Long, timeMs: Long) {
            vm.onTouchStart(finger)
            fingers.onDown(finger, GestureController(400f, 40f, 1f), 200f, 300f, timeMs)
        }
        start()
        val top = snapshot.active!!.y
        down(FINGER, 0)
        fingers.onMove(FINGER, 200f, 330f, 20)
        run(100)
        assertEquals(top - 2, snapshot.active!!.y)

        down(SECOND, 100)
        fingers.onMove(SECOND, 200f, 330f, 120)
        fingers.onUp(FINGER, 200f, 400f, 130)
        run(100)
        assertEquals(top - 4, snapshot.active!!.y, "still a slow drop, and no hard drop")

        fingers.onUp(SECOND, 200f, 330f, 600)
        run(100)
        assertEquals(top - 4, snapshot.active!!.y, "released")
        assertEquals(0, snapshot.stats.pieces)
    }

    /**
     * The seed-42 game with its I on the floor, 1 ms before its lock, which no step can put off any more.
     * [rowsBelowTheTop] are the highest rows of the board from row 18, where the O spawns.
     */
    private fun restore(rowsBelowTheTop: List<String>, records: GameRecords = NoGameRecords) {
        val saved = Game(GameConfig(seed = 42)).also { it.start() }.save()
        val rows = rowsBelowTheTop + List(18) { ".........." }
        vm = GameViewModel(
            configFactory = { GameConfig(seed = 42) },
            records = records,
            initialGame = saved.copy(
                boardText = Board.fromText(rows.joinToString("\n")).toText(rows = Board.HEIGHT),
                active = ActivePiece(PieceType.I, Rotation.SPAWN, 3, -2),
                lowestY = -2,
                lockTimerMs = saved.config.lockDelayMs - 1,
                lockResets = saved.config.maxLockResets,
            ),
        )
        vm.resume()
        vm.advanceFrame(0)
    }

    private fun TestScope.collectEvents(): List<GameEvent> {
        val received = mutableListOf<GameEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { received += it } }
        return received
    }

    /** What the input did comes first, then what the time of the same frame did. */
    @Test
    fun aFrameWithAStepAndAnAutomaticLockGivesTheEventsOfBothInOrder() = runTest {
        restore(rowsBelowTheTop = List(2) { ".........." })
        val received = collectEvents()
        vm.onTouchStart(FINGER)
        stepLeft()
        run(FRAME_MS)

        val expected = listOf(
            GameEvent.Moved,
            GameEvent.PieceLocked(PieceType.I, ActivePiece(PieceType.I, Rotation.SPAWN, 2, -2).cells()),
            GameEvent.Spawned(PieceType.O),
        )
        assertEquals(expected, received)
        assertEquals(O_SPAWN, snapshot.active)
    }

    @Test
    fun aGameThatEndsByAnAutomaticLockInAFrameWithAStepIsRecordedOnce() = runTest {
        val recorded = mutableListOf<Pair<GameSnapshot, GameOverReason>>()
        val records = object : GameRecords by NoGameRecords {
            override suspend fun onGameOver(
                config: GameConfig,
                final: GameSnapshot,
                reason: GameOverReason,
            ): GameOverSummary {
                recorded += final to reason
                return GameOverSummary.Score(1)
            }
        }
        restore(rowsBelowTheTop = List(3) { "....##...." }, records)
        val received = collectEvents()
        vm.onTouchStart(FINGER)
        stepLeft()
        run(FRAME_MS)
        run(FRAME_MS)

        val expected = listOf(
            GameEvent.Moved,
            GameEvent.PieceLocked(PieceType.I, ActivePiece(PieceType.I, Rotation.SPAWN, 2, -2).cells()),
            GameEvent.GameOver(GameOverReason.BLOCK_OUT),
        )
        assertEquals(expected, received)
        assertEquals(GameStatus.GAME_OVER, snapshot.status)
        assertEquals(listOf(snapshot to GameOverReason.BLOCK_OUT), recorded)
        assertEquals(GameOverSummary.Score(1), vm.gameOverSummary.value)
    }

    @Test
    fun twoFlicksWithinOneFrameBothDrop() {
        start()
        touchAndFlick()
        touchAndFlick()
        run(FRAME_MS)
        assertEquals(2, snapshot.stats.pieces)
    }

    @Test
    fun aFlickOnThePieceItStartedOnDrops() {
        start()
        vm.onTouchStart(FINGER)
        run(500)
        flick()
        run(1)
        assertEquals(1, snapshot.stats.pieces)
    }

    @Test
    fun aSlowDropEndsWithItsPieceAndANewTouchStartsAnother() {
        start()
        vm.onTouchStart(FINGER)
        send(Input.SoftDropPressed)
        run(SOFT_LOCK_MS)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(19L, snapshot.score)

        run(900)
        assertEquals(O_SPAWN, snapshot.active)
        send(Input.SoftDropReleased, Input.HardDrop)
        run(99)
        assertEquals(O_SPAWN, snapshot.active)
        run(1)
        assertEquals(O_SPAWN.moved(0, -1), snapshot.active)

        vm.onTouchStart(FINGER)
        send(Input.SoftDropPressed)
        run(100)
        assertEquals(O_SPAWN.moved(0, -3), snapshot.active)
        assertEquals(21L, snapshot.score)
    }

    @Test
    fun aRestartForgetsTheLocksOfTheGameBefore() {
        lockTheFirstPiece()
        vm.restart()
        assertNull(snapshot.hold)
        touchAndFlick()
        run(1)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(GameStatus.PLAYING, snapshot.status)
    }

    /** The rules are about touches: what is queued directly is applied as it is. */
    @Test
    fun anInputThatIsNotATouchIsNotHeldBack() {
        lockTheFirstPiece()
        vm.onInput(Input.HardDrop)
        run(1)
        assertEquals(2, snapshot.stats.pieces)
    }

    private companion object {
        /** The I needs 19 s to the floor and the lock delay of 500 ms, which counts its landing step. */
        const val AUTO_LOCK_MS = 19_499L

        /** The same with soft drop, 19 rows of 50 ms. */
        const val SOFT_LOCK_MS = 1449L
        const val FRAME_MS = 16L
        const val FINGER = 3L
        const val SECOND = 4L
        val O_SPAWN = ActivePiece(PieceType.O, Rotation.SPAWN, 4, 18)
    }
}
