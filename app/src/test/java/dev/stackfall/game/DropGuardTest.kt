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

    private fun touch(queued: List<Input> = emptyList()) = guard.onTouchStart(queued)

    private fun allows(input: Input, nowMs: Long = LATE, queued: List<Input> = emptyList()) =
        guard.allows(input, queued, nowMs)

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
    fun aTouchFromBeforeALockNeverDropsTheNextPiece() {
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

    /** The next finger can be down before the frame that applies the flick before it. */
    @Test
    fun aTouchThatStartsBehindAQueuedHardDropBelongsToTheNextPiece() {
        val queued = listOf(Input.SoftDropPressed, Input.SoftDropReleased, Input.HardDrop)
        touch(queued)
        guard.onEvents(hardDropLock, nowMs = 1000)
        assertTrue(allows(Input.HardDrop, nowMs = 1000))
        assertTrue(allows(Input.SoftDropPressed, nowMs = 1000))
    }

    @Test
    fun twoFlicksWithinOneFrameBothDrop() {
        guard.onEvents(autoLock, nowMs = 1000)
        touch(queued = listOf(Input.HardDrop))
        assertTrue(allows(Input.HardDrop, nowMs = 1000, queued = listOf(Input.HardDrop)))
    }

    private companion object {
        const val LATE = 100_000L
    }
}
