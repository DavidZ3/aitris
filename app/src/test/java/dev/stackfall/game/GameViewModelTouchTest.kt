package dev.stackfall.game

import dev.stackfall.MainDispatcherRule
import dev.stackfall.engine.ActivePiece
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.engine.PieceType
import dev.stackfall.engine.Rotation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Rule

/**
 * How the drops of a touch reach the game (APP.md section 3, "Drops of a touch"). A seed-42 game: an I, an
 * O, then a J. Left alone the I locks at 19499 ms (ENGINE.md 14.5), and the O spawns at y 18.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModelTouchTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val vm = GameViewModel(configFactory = { GameConfig(seed = 42) })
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

    private fun send(vararg inputs: Input) = inputs.forEach(vm::onTouchInput)

    /** What a flick down gives (APP.md section 8). */
    private fun flick() = send(Input.SoftDropPressed, Input.SoftDropReleased, Input.HardDrop)

    private fun touchAndFlick() {
        vm.onTouchStart()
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
        vm.onTouchStart()
        send(Input.MoveLeftPressed, Input.MoveLeftReleased)
        run(1)
        assertEquals(O_SPAWN.moved(-1, 0), snapshot.active)

        vm.onTouchStart()
        send(Input.Hold)
        run(1)
        assertEquals(PieceType.O, snapshot.hold)
        assertEquals(PieceType.J, snapshot.active?.type)

        vm.onTouchStart()
        send(Input.RotateCw)
        run(1)
        assertEquals(Rotation.RIGHT, snapshot.active?.rotation)
    }

    @Test
    fun aHoldDoesNotEndTheTimeAfterAnAutomaticLock() {
        lockTheFirstPiece()
        vm.onTouchStart()
        send(Input.Hold)
        run(150)
        touchAndFlick()
        run(49)
        assertEquals(1, snapshot.stats.pieces)
        run(1)
        touchAndFlick()
        run(1)
        assertEquals(2, snapshot.stats.pieces)
    }

    @Test
    fun aPauseDoesNotUseUpTheTime() {
        lockTheFirstPiece()
        run(100)
        vm.pause()
        nowMs += 60_000
        vm.advanceFrame(nowMs * 1_000_000)
        vm.resume()
        run(99)
        touchAndFlick()
        run(1)
        assertEquals(1, snapshot.stats.pieces)
        touchAndFlick()
        run(1)
        assertEquals(2, snapshot.stats.pieces)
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
        vm.onTouchStart()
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

    @Test
    fun aFlickThatStartsBeforeALockAndLiftsLongAfterItDoesNotDrop() {
        start()
        run(AUTO_LOCK_MS - 1)
        vm.onTouchStart()
        run(1)
        assertEquals(1, snapshot.stats.pieces)
        run(500)
        flick()
        run(100)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(O_SPAWN, snapshot.active)
    }

    @Test
    fun aTouchFromBeforeALockStillMovesRotatesAndHoldsTheNextPiece() {
        start()
        run(AUTO_LOCK_MS - 1)
        vm.onTouchStart()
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
    fun aFlickOnThePieceItStartedOnDrops() {
        start()
        vm.onTouchStart()
        run(500)
        flick()
        run(1)
        assertEquals(1, snapshot.stats.pieces)
    }

    @Test
    fun aSlowDropEndsWithItsPieceAndANewTouchStartsAnother() {
        start()
        vm.onTouchStart()
        send(Input.SoftDropPressed)
        run(SOFT_LOCK_MS)
        assertEquals(1, snapshot.stats.pieces)
        assertEquals(19L, snapshot.score)

        run(900)
        assertEquals(O_SPAWN, snapshot.active)
        send(Input.SoftDropReleased)
        run(99)
        assertEquals(O_SPAWN, snapshot.active)
        run(1)
        assertEquals(O_SPAWN.moved(0, -1), snapshot.active)

        vm.onTouchStart()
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
        val O_SPAWN = ActivePiece(PieceType.O, Rotation.SPAWN, 4, 18)
    }
}
