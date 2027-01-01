package dev.aitris.feedback

import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Cell
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.engine.SavedGame
import dev.aitris.engine.TSpinKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rule of ADR 0026: what is said about a lock, and when. */
class CalloutPickerTest {

    private val picker = CalloutPicker()

    private val locked = GameEvent.PieceLocked(PieceType.T, listOf(Cell(0, 0)))
    private val spawned = GameEvent.Spawned(PieceType.I)
    private val goal = GameEvent.GameOver(GameOverReason.GOAL_REACHED)

    @Test
    fun aTSpinIsNamedByItsKindAndItsRows() {
        val feats = mapOf(
            tSpin(TSpinKind.FULL, 0) to Feat.T_SPIN,
            tSpin(TSpinKind.FULL, 1) to Feat.T_SPIN_SINGLE,
            tSpin(TSpinKind.FULL, 2) to Feat.T_SPIN_DOUBLE,
            tSpin(TSpinKind.FULL, 3) to Feat.T_SPIN_TRIPLE,
            tSpin(TSpinKind.MINI, 0) to Feat.MINI_T_SPIN,
            tSpin(TSpinKind.MINI, 1) to Feat.MINI_T_SPIN_SINGLE,
            tSpin(TSpinKind.MINI, 2) to Feat.MINI_T_SPIN_DOUBLE,
        )
        for ((event, feat) in feats) {
            val clear = if (event.lines > 0) arrayOf(lines(event.lines)) else emptyArray()
            assertEquals(listOf(Callout(feat)), said(locked, event, *clear, spawned), "$event")
        }
    }

    @Test
    fun onlyFourPlainRowsAreNamed() {
        for (count in 1..3) assertEquals(emptyList(), said(locked, lines(count), spawned), "$count rows")
        assertEquals(listOf(Callout(Feat.QUAD)), said(locked, lines(4), spawned))
    }

    @Test
    fun backToBackIsAddedToTheNameOfTheClear() {
        assertEquals(listOf(Callout(Feat.QUAD, backToBack = true)), said(locked, lines(4, backToBack = true), spawned))
        assertEquals(
            listOf(Callout(Feat.T_SPIN_DOUBLE, backToBack = true)),
            said(locked, tSpin(TSpinKind.FULL, 2), lines(2, backToBack = true), spawned),
        )
    }

    @Test
    fun aFullClearWinsOverEverythingAndIsNotCalledBackToBack() {
        val fullClear = listOf(Callout(Feat.FULL_CLEAR))
        assertEquals(fullClear, said(locked, lines(1), GameEvent.FullClear, spawned))
        assertEquals(fullClear, said(locked, lines(4, backToBack = true), GameEvent.FullClear, spawned))
        assertEquals(
            fullClear,
            said(locked, tSpin(TSpinKind.FULL, 2), lines(2, backToBack = true), GameEvent.FullClear, spawned),
        )
    }

    @Test
    fun combosLevelUpsAndNewJunkNeitherSpeakNorHideTheCallout() {
        assertEquals(
            emptyList(),
            said(locked, lines(1, combo = 9), GameEvent.LevelUp(2), GameEvent.JunkAdded(1), spawned),
        )
        assertEquals(
            listOf(Callout(Feat.QUAD)),
            said(locked, lines(4, combo = 9), GameEvent.LevelUp(2), GameEvent.JunkAdded(1), spawned),
        )
        assertEquals(
            listOf(Callout(Feat.FULL_CLEAR)),
            said(locked, lines(4), GameEvent.FullClear, GameEvent.LevelUp(2), GameEvent.JunkAdded(4), spawned),
        )
    }

    /** A Zen clear after which the next piece has no room: the board is emptied before that piece comes. */
    @Test
    fun anEmptiedZenBoardDoesNotHideTheCallout() {
        assertEquals(listOf(Callout(Feat.QUAD)), said(locked, lines(4), GameEvent.BoardReset, spawned))
    }

    @Test
    fun theCalloutWaitsForTheEndOfTheLock() {
        assertEquals(emptyList(), said(locked, tSpin(TSpinKind.FULL, 2), lines(2), GameEvent.FullClear))
        assertEquals(Callout(Feat.FULL_CLEAR), picker.pick(spawned))
        assertNull(picker.pick(spawned), "said twice")
    }

    @Test
    fun theLockThatReachesTheGoalIsNamedAndALostGameIsNot() {
        assertEquals(listOf(Callout(Feat.QUAD)), said(locked, lines(4), goal))
        for (reason in listOf(GameOverReason.BLOCK_OUT, GameOverReason.LOCK_OUT)) {
            assertEquals(emptyList(), said(locked, lines(4), GameEvent.GameOver(reason)), "$reason")
            // Nor at the start of the next game.
            assertEquals(emptyList(), said(spawned), "$reason")
        }
    }

    @Test
    fun aLockAfterACalloutStartsAfresh() {
        said(locked, tSpin(TSpinKind.FULL, 0), spawned)
        assertEquals(emptyList(), said(locked, lines(2), spawned))
    }

    @Test
    fun resetForgetsWhatWasHeldBack() {
        said(locked, lines(4))
        picker.reset()
        assertNull(picker.pick(spawned))
    }

    @Test
    fun movesRotationsAndHoldsSayNothing() {
        assertEquals(emptyList(), said(GameEvent.Moved, GameEvent.Rotated, GameEvent.Held(PieceType.T), spawned))
        assertEquals(emptyList(), said(locked, GameEvent.BoardReset, spawned))
    }

    @Test
    fun aRealBackToBackTSpinDoubleIsNamedOnce() {
        // A block further up keeps the board from being empty.
        val events = drop(listOf("#.........", "..........", "##.#######", "#...######"), backToBack = true)
        assertTrue(events.any { it is GameEvent.LinesCleared && it.backToBack }, "no back to back: $events")
        assertEquals(listOf(Callout(Feat.T_SPIN_DOUBLE, backToBack = true)), events.mapNotNull(picker::pick))
    }

    @Test
    fun aRealTSpinDoubleThatEmptiesTheBoardIsAFullClear() {
        val events = drop(listOf("##.#######", "#...######"), backToBack = true)
        assertTrue(events.any { it is GameEvent.TSpin }, "no T-spin: $events")
        assertEquals(listOf(Callout(Feat.FULL_CLEAR)), events.mapNotNull(picker::pick))
    }

    @Test
    fun aRealFullClearAtTheGoalOfASprintIsNamed() {
        val sprint = GameConfig(seed = 1, mode = GameMode.SPRINT, sprintGoal = 2)
        val events = drop(listOf("##.#######", "#...######"), sprint)
        assertEquals(goal, events.last())
        assertEquals(listOf(Callout(Feat.FULL_CLEAR)), events.mapNotNull(picker::pick))
    }

    /** Drops a T that was just rotated into the slot at the bottom of [rows]. */
    private fun drop(
        rows: List<String>,
        config: GameConfig = GameConfig(seed = 1),
        backToBack: Boolean = false,
    ): List<GameEvent> {
        val start: SavedGame = Game(config).also { it.start() }.save()
        val saved = start.copy(
            boardText = rows.joinToString("\n"),
            active = ActivePiece(PieceType.T, Rotation.SPAWN, 1, -1),
            lowestY = -1,
            lastActionWasRotation = true,
            backToBack = backToBack,
        )
        return Game.restore(saved).also { it.resume() }.tick(0, listOf(Input.HardDrop)).events
    }

    /** What is said about [events], picked in order. */
    private fun said(vararg events: GameEvent): List<Callout> = events.mapNotNull(picker::pick)

    private fun tSpin(kind: TSpinKind, lines: Int) = GameEvent.TSpin(kind, lines)

    private fun lines(count: Int, backToBack: Boolean = false, combo: Int = 0) =
        GameEvent.LinesCleared(rows = List(count) { it }, points = 100, combo = combo, backToBack = backToBack)
}
