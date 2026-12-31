package dev.stackfall.game

import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.Input
import dev.stackfall.engine.PieceType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The rules of APP.md section 3, "Drops of a touch". */
class DropGuardTest {
    private val guard = DropGuard()

    private val lock = GameEvent.PieceLocked(PieceType.T, emptyList())
    private val spawn = GameEvent.Spawned(PieceType.T)
    private val autoLock = listOf(lock, spawn)
    private val hardDropLock = listOf(GameEvent.HardDropped(3), lock, spawn)

    private val noDrops =
        listOf(
            Input.MoveLeftPressed, Input.MoveLeftReleased, Input.MoveRightPressed, Input.MoveRightReleased,
            Input.RotateCw, Input.RotateCcw, Input.Hold, Input.SoftDropReleased,
        )

    private fun touch() = guard.onTouchStart()

    private fun accepts(input: Input, nowMs: Long = LATE) = guard.accepts(input, nowMs)

    /** The game after an input of the touch that moved the piece by a column. */
    private fun step(nowMs: Long = 1000) = guard.onEvents(listOf(GameEvent.Moved), nowMs, byTouch = true)

    private fun lockUnderTheFinger() {
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
    }

    @Test
    fun theFirstTouchOfAGameMayDrop() {
        touch()
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 0))
        assertTrue(accepts(Input.HardDrop, nowMs = 0))
    }

    @Test
    fun aHardDropIsIgnoredForTwoHundredMsAfterAnAutomaticLock() {
        fun hardDropAt(nowMs: Long): Boolean {
            guard.onEvents(autoLock, nowMs = 1000)
            touch()
            return accepts(Input.HardDrop, nowMs)
        }
        val allowed = listOf<Long>(1000, 1199, 1200, 1201).map { hardDropAt(it) }
        assertEquals(listOf(false, false, true, true), allowed)
    }

    @Test
    fun aHardDropStraightAfterAHardDropIsNotIgnored() {
        guard.onEvents(hardDropLock, nowMs = 1000)
        touch()
        assertTrue(accepts(Input.HardDrop, nowMs = 1000))
    }

    @Test
    fun aHardDropEndsTheTimeAfterAnEarlierAutomaticLock() {
        guard.onEvents(autoLock, nowMs = 1000)
        guard.onEvents(hardDropLock, nowMs = 1050)
        touch()
        assertTrue(accepts(Input.HardDrop, nowMs = 1060))
    }

    @Test
    fun anAutomaticLockAfterAHardDropInTheSameFrameCounts() {
        guard.onEvents(hardDropLock + autoLock, nowMs = 1000)
        touch()
        assertFalse(accepts(Input.HardDrop, nowMs = 1199))
    }

    @Test
    fun theOtherEventsOfALockDoNotChangeWhatCausedIt() {
        val events = listOf(GameEvent.HardDropped(0), lock, GameEvent.LinesCleared(listOf(0), 100, 0, false), spawn)
        guard.onEvents(events, nowMs = 1000)
        guard.onEvents(listOf(GameEvent.Moved), nowMs = 1010)
        touch()
        assertTrue(accepts(Input.HardDrop, nowMs = 1020))
    }

    @Test
    fun eventsWithoutALockDoNotRestartTheTime() {
        guard.onEvents(autoLock, nowMs = 1000)
        guard.onEvents(listOf(GameEvent.Moved, GameEvent.Held(PieceType.I), spawn), nowMs = 1150)
        guard.onEvents(emptyList(), nowMs = 1190)
        touch()
        assertFalse(accepts(Input.HardDrop, nowMs = 1199))
    }

    @Test
    fun anIgnoredHardDropEndsTheTime() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        assertFalse(accepts(Input.HardDrop, nowMs = 1050))
        touch()
        assertTrue(accepts(Input.HardDrop, nowMs = 1100))
    }

    @Test
    fun anIgnoredSlowDropDoesNotEndTheTime() {
        lockUnderTheFinger()
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 1050))
        touch()
        assertFalse(accepts(Input.HardDrop, nowMs = 1100))
    }

    @Test
    fun theNextAutomaticLockStartsTheTimeAgain() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        accepts(Input.HardDrop, nowMs = 1050)
        guard.onEvents(autoLock, nowMs = 5000)
        assertFalse(accepts(Input.HardDrop, nowMs = 5199))
    }

    @Test
    fun aResumeEndsTheTime() {
        guard.onEvents(autoLock, nowMs = 1000)
        guard.onResume()
        touch()
        assertTrue(accepts(Input.HardDrop, nowMs = 1000))
    }

    @Test
    fun aFingerThatWasDownAtTheLockMayPullAfterTheTime() {
        val allowed = listOf<Long>(1000, 1199, 1200, 1201).map {
            lockUnderTheFinger()
            accepts(Input.SoftDropPressed, nowMs = it)
        }
        assertEquals(listOf(false, false, true, true), allowed)
    }

    @Test
    fun aFingerThatWasDownAtTheLockMayFlickAfterTheTime() {
        lockUnderTheFinger()
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1200))
        accepts(Input.SoftDropReleased, nowMs = 1280)
        assertTrue(accepts(Input.HardDrop, nowMs = 1280))
    }

    @Test
    fun aPullThatBeganInTheTimeIsOverUntilTheFingerLifts() {
        lockUnderTheFinger()
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 1199))
        assertFalse(accepts(Input.HardDrop, nowMs = 1300))
        touch()
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1310))
    }

    @Test
    fun aFingerInASlowDropAtTheLockDropsNothingUntilItIsLifted() {
        touch()
        accepts(Input.SoftDropPressed, nowMs = 900)
        guard.onEvents(autoLock, nowMs = 1000)
        assertFalse(accepts(Input.SoftDropPressed))
        accepts(Input.SoftDropReleased)
        assertFalse(accepts(Input.HardDrop))
        touch()
        assertTrue(accepts(Input.SoftDropPressed))
        assertTrue(accepts(Input.HardDrop))
    }

    @Test
    fun aSlowDropThatEndedBeforeTheLockBlocksNothing() {
        touch()
        accepts(Input.SoftDropPressed, nowMs = 700)
        accepts(Input.SoftDropReleased, nowMs = 800)
        guard.onEvents(autoLock, nowMs = 1000)
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1200))
    }

    /** A pause can lose the release of a slow drop (the queue is emptied). */
    @Test
    fun aNewTouchIsInNoSlowDrop() {
        touch()
        accepts(Input.SoftDropPressed, nowMs = 900)
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1200))
    }

    @Test
    fun aNewTouchAfterTheLockMayDropAgain() {
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        assertTrue(accepts(Input.HardDrop))
        assertTrue(accepts(Input.SoftDropPressed))
    }

    @Test
    fun aNewTouchMaySlowDropDuringTheTimeAfterAnAutomaticLock() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1000))
    }

    @Test
    fun everythingElseIsAlwaysAllowed() {
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
        assertEquals(emptyList(), noDrops.filterNot { accepts(it, nowMs = 1000) }, "touch from before the lock")
        touch()
        assertEquals(emptyList(), noDrops.filterNot { accepts(it, nowMs = 1000) }, "touch from after the lock")
    }

    @Test
    fun aTouchThatMovedTheNewPieceMaySlowDropItAtOnceButNotHardDropIt() {
        lockUnderTheFinger()
        step(nowMs = 1050)
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1050))
        assertFalse(accepts(Input.HardDrop, nowMs = 1199))
    }

    @Test
    fun aTouchThatMovedTheNewPieceMayHardDropItAfterTheTime() {
        lockUnderTheFinger()
        step(nowMs = 1050)
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1150))
        assertTrue(accepts(Input.HardDrop, nowMs = 1200))
    }

    @Test
    fun aMoveOfThePieceBeforeTheLockDoesNotCount() {
        touch()
        step(nowMs = 900)
        guard.onEvents(autoLock, nowMs = 1000)
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 1100))
    }

    @Test
    fun aTouchHasToMoveEachNewPieceAgain() {
        lockUnderTheFinger()
        step()
        guard.onEvents(autoLock, nowMs = 5000)
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 5100))
    }

    @Test
    fun onlyAMoveThatHappenedCounts() {
        // A step against the wall gives no event. A rotation or a hold is no sideways move.
        for (events in listOf(emptyList(), listOf(GameEvent.Rotated), listOf(GameEvent.Held(PieceType.T), spawn))) {
            lockUnderTheFinger()
            guard.onEvents(events, nowMs = 1000, byTouch = true)
            assertFalse(accepts(Input.SoftDropPressed, nowMs = 1100), "$events")
        }
    }

    @Test
    fun aMoveThatIsNotOfTheTouchDoesNotCount() {
        lockUnderTheFinger()
        guard.onEvents(listOf(GameEvent.Moved), nowMs = 1000)
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 1100))
    }

    private companion object {
        const val LATE = 100_000L
    }
}
