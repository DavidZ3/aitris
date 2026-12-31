package dev.aitris.game

import dev.aitris.engine.GameEvent
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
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

    private fun touch(finger: Long = FINGER) = guard.onTouchStart(finger)

    private fun accepts(input: Input, nowMs: Long = LATE, finger: Long = FINGER) = guard.accepts(finger, input, nowMs)

    /** The game after an input of the finger that moved the piece by a column. */
    private fun step(nowMs: Long = 1000, finger: Long = FINGER) = guard.onEvents(listOf(GameEvent.Moved), nowMs, finger)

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
    fun anIgnoredHardDropOfAFingerThatWasDownAtTheLockEndsTheTimeToo() {
        lockUnderTheFinger()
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
    fun aResumeEndsTheTimeAfterALockUnderTheFinger() {
        lockUnderTheFinger()
        guard.onResume()
        touch()
        assertTrue(accepts(Input.HardDrop, nowMs = 1000))
    }

    @Test
    fun aResumeEndsTheTimeAfterATouchSinceTheLockToo() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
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

    /** However late: a slow drop can be seen and stopped, a hard drop cannot. */
    @Test
    fun aFingerThatWasDownAtTheLockNeverHardDropsTheNextPiece() {
        for (nowMs in listOf(1000, 1199, 1200, LATE)) {
            lockUnderTheFinger()
            assertFalse(accepts(Input.HardDrop, nowMs), "at $nowMs")
        }
    }

    @Test
    fun aFingerThatWasDownAtTheLockOfAHardDropNeverHardDropsTheNextPiece() {
        touch()
        guard.onEvents(hardDropLock, nowMs = 1000)
        assertFalse(accepts(Input.HardDrop))
    }

    @Test
    fun theIgnoredFlickOfAnOldFingerHoldsNothingBackFromTheNextTouch() {
        lockUnderTheFinger()
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1200))
        assertTrue(accepts(Input.SoftDropReleased, nowMs = 1280))
        assertFalse(accepts(Input.HardDrop, nowMs = 1280))
        touch()
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1280))
        assertTrue(accepts(Input.HardDrop, nowMs = 1280))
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
        assertFalse(accepts(Input.HardDrop))
    }

    @Test
    fun aTouchHasToMoveEachNewPieceAgain() {
        lockUnderTheFinger()
        step()
        guard.onEvents(autoLock, nowMs = 5000)
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 5100))
        assertFalse(accepts(Input.HardDrop))
    }

    @Test
    fun onlyAMoveThatHappenedCounts() {
        // A step against the wall gives no event. A rotation or a hold is no sideways move.
        for (events in listOf(emptyList(), listOf(GameEvent.Rotated), listOf(GameEvent.Held(PieceType.T), spawn))) {
            lockUnderTheFinger()
            guard.onEvents(events, nowMs = 1000, FINGER)
            assertFalse(accepts(Input.SoftDropPressed, nowMs = 1100), "$events")
            assertFalse(accepts(Input.HardDrop), "$events")
        }
    }

    @Test
    fun aMoveThatIsNotOfTheTouchDoesNotCount() {
        lockUnderTheFinger()
        guard.onEvents(listOf(GameEvent.Moved), nowMs = 1000)
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 1100))
        assertFalse(accepts(Input.HardDrop))
    }

    // Two fingers: each is new or old for itself.

    @Test
    fun aFingerThatGoesDownAfterTheLockDoesNotMakeAnOlderOneNew() {
        lockUnderTheFinger()
        touch(SECOND)
        assertFalse(accepts(Input.SoftDropPressed, nowMs = 1199))
        assertTrue(accepts(Input.SoftDropPressed, nowMs = 1199, finger = SECOND))
        assertFalse(accepts(Input.HardDrop))
        assertTrue(accepts(Input.HardDrop, finger = SECOND))
    }

    @Test
    fun twoFingersThatGoDownAfterTheLockAreBothNew() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        touch(SECOND)
        assertTrue(accepts(Input.HardDrop))
        assertTrue(accepts(Input.HardDrop, finger = SECOND))
    }

    @Test
    fun aLockMakesEveryFingerThatIsDownOld() {
        touch()
        touch(SECOND)
        guard.onEvents(autoLock, nowMs = 1000)
        assertFalse(accepts(Input.HardDrop))
        assertFalse(accepts(Input.HardDrop, finger = SECOND))
    }

    @Test
    fun aStepMakesOnlyItsOwnFingerNew() {
        touch(SECOND)
        lockUnderTheFinger()
        step(finger = SECOND)
        assertFalse(accepts(Input.HardDrop))
        assertTrue(accepts(Input.HardDrop, finger = SECOND))
    }

    @Test
    fun theTimeAfterAnAutomaticLockHoldsForBothFingersAndEndsForBoth() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        touch(SECOND)
        assertFalse(accepts(Input.HardDrop, nowMs = 1100))
        assertTrue(accepts(Input.HardDrop, nowMs = 1110, finger = SECOND))
    }

    private companion object {
        const val LATE = 100_000L
        const val FINGER = 7L
        const val SECOND = 8L
    }
}
