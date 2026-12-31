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

    private fun allows(input: Input, nowMs: Long = LATE) = guard.allows(input, nowMs)

    /** The game after an input of the touch that moved the piece by a column. */
    private fun step(nowMs: Long = 1000) = guard.onEvents(listOf(GameEvent.Moved), nowMs, byTouch = true)

    private fun lockUnderTheFinger() {
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
    }

    @Test
    fun theFirstTouchOfAGameMayDrop() {
        touch()
        assertTrue(allows(Input.SoftDropPressed, nowMs = 0))
        assertTrue(allows(Input.HardDrop, nowMs = 0))
    }

    @Test
    fun aHardDropIsIgnoredForTwoHundredMsAfterAnAutomaticLock() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        val allowed = listOf<Long>(1000, 1199, 1200, 1201).map { allows(Input.HardDrop, nowMs = it) }
        assertEquals(listOf(false, false, true, true), allowed)
    }

    @Test
    fun aHardDropStraightAfterAHardDropIsNotIgnored() {
        guard.onEvents(hardDropLock, nowMs = 1000)
        touch()
        assertTrue(allows(Input.HardDrop, nowMs = 1000))
    }

    @Test
    fun aHardDropEndsTheTimeAfterAnEarlierAutomaticLock() {
        guard.onEvents(autoLock, nowMs = 1000)
        guard.onEvents(hardDropLock, nowMs = 1050)
        touch()
        assertTrue(allows(Input.HardDrop, nowMs = 1060))
    }

    @Test
    fun anAutomaticLockAfterAHardDropInTheSameFrameCounts() {
        guard.onEvents(hardDropLock + autoLock, nowMs = 1000)
        touch()
        assertFalse(allows(Input.HardDrop, nowMs = 1199))
    }

    @Test
    fun theOtherEventsOfALockDoNotChangeWhatCausedIt() {
        val events = listOf(GameEvent.HardDropped(0), lock, GameEvent.LinesCleared(listOf(0), 100, 0, false), spawn)
        guard.onEvents(events, nowMs = 1000)
        guard.onEvents(listOf(GameEvent.Moved), nowMs = 1010)
        touch()
        assertTrue(allows(Input.HardDrop, nowMs = 1020))
    }

    @Test
    fun eventsWithoutALockDoNotRestartTheTime() {
        guard.onEvents(autoLock, nowMs = 1000)
        guard.onEvents(listOf(GameEvent.Moved, GameEvent.Held(PieceType.I), spawn), nowMs = 1150)
        guard.onEvents(emptyList(), nowMs = 1190)
        touch()
        assertFalse(allows(Input.HardDrop, nowMs = 1199))
        assertTrue(allows(Input.HardDrop, nowMs = 1200))
    }

    @Test
    fun aTouchFromBeforeALockThatStepsNoMoreDropsNothing() {
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
        assertFalse(allows(Input.HardDrop))
        assertFalse(allows(Input.SoftDropPressed))
    }

    @Test
    fun aNewTouchAfterTheLockMayDropAgain() {
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        assertTrue(allows(Input.HardDrop))
        assertTrue(allows(Input.SoftDropPressed))
    }

    @Test
    fun aNewTouchMaySlowDropDuringTheTimeAfterAnAutomaticLock() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch()
        assertTrue(allows(Input.SoftDropPressed, nowMs = 1000))
    }

    @Test
    fun everythingElseIsAlwaysAllowed() {
        touch()
        guard.onEvents(autoLock, nowMs = 1000)
        assertEquals(emptyList(), noDrops.filterNot { allows(it, nowMs = 1000) }, "touch from before the lock")
        touch()
        assertEquals(emptyList(), noDrops.filterNot { allows(it, nowMs = 1000) }, "touch from after the lock")
    }

    @Test
    fun aTouchThatMovedTheNewPieceMayDropIt() {
        lockUnderTheFinger()
        step()
        assertTrue(allows(Input.SoftDropPressed))
        assertTrue(allows(Input.HardDrop))
    }

    @Test
    fun aTouchThatMovedTheNewPieceStillWaitsForTheHardDrop() {
        lockUnderTheFinger()
        step(nowMs = 1050)
        assertTrue(allows(Input.SoftDropPressed, nowMs = 1050))
        val allowed = listOf<Long>(1050, 1199, 1200).map { allows(Input.HardDrop, nowMs = it) }
        assertEquals(listOf(false, false, true), allowed)
    }

    @Test
    fun aMoveOfThePieceBeforeTheLockDoesNotCount() {
        touch()
        step(nowMs = 900)
        guard.onEvents(autoLock, nowMs = 1000)
        assertFalse(allows(Input.SoftDropPressed))
        assertFalse(allows(Input.HardDrop))
    }

    @Test
    fun aTouchHasToMoveEachNewPieceAgain() {
        lockUnderTheFinger()
        step()
        guard.onEvents(autoLock, nowMs = 5000)
        assertFalse(allows(Input.SoftDropPressed))
        step(nowMs = 5100)
        assertTrue(allows(Input.SoftDropPressed))
    }

    @Test
    fun onlyAMoveThatHappenedCounts() {
        lockUnderTheFinger()
        // A step against the wall gives no event. A rotation or a hold is no sideways move.
        for (events in listOf(emptyList(), listOf(GameEvent.Rotated), listOf(GameEvent.Held(PieceType.T), spawn))) {
            guard.onEvents(events, nowMs = 1000, byTouch = true)
            assertFalse(allows(Input.SoftDropPressed), "$events")
        }
    }

    @Test
    fun aMoveThatIsNotOfTheTouchDoesNotCount() {
        lockUnderTheFinger()
        guard.onEvents(listOf(GameEvent.Moved), nowMs = 1000)
        assertFalse(allows(Input.SoftDropPressed))
    }

    private companion object {
        const val LATE = 100_000L
    }
}
