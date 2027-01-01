package dev.aitris.feedback

import dev.aitris.engine.Board
import dev.aitris.engine.Cell
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EffectPickerTest {

    private var time = 1_000L
    private val picker = EffectPicker { time }

    private val locked = GameEvent.PieceLocked(PieceType.I, listOf(Cell(0, 0)))
    private val single = lines(1)
    private val quad = lines(4)
    private val levelUp = GameEvent.LevelUp(level = 2)
    private val spawned = GameEvent.Spawned(PieceType.T)
    private val over = GameEvent.GameOver(GameOverReason.LOCK_OUT)

    @Test
    fun aLockIsHeardOnceTheActionHasEnded() {
        assertEquals(listOf<GameEvent>(locked), heard(GameEvent.HardDropped(5), locked, spawned))
        assertNull(picker.pick(locked))
    }

    @Test
    fun aClearReplacesTheLock() {
        assertEquals(listOf<GameEvent>(single), heard(locked, single, spawned))
    }

    @Test
    fun aLevelUpReplacesAClearOfFewerThanFourRows() {
        assertEquals(listOf<GameEvent>(levelUp), heard(locked, lines(3), levelUp, spawned))
    }

    @Test
    fun fourRowsAreHeardAheadOfTheLevelUp() {
        assertEquals(listOf<GameEvent>(quad), heard(locked, quad, levelUp, spawned))
    }

    @Test
    fun gameOverIsTheOnlySoundOfTheActionThatEndedTheGame() {
        assertEquals(listOf<GameEvent>(over), heard(locked, over))
        assertEquals(listOf<GameEvent>(over), heard(locked, quad, levelUp, over))
        assertEquals(listOf<GameEvent>(over), heard(GameEvent.Held(PieceType.I), over))
        // Nothing is left over for the next spawn.
        assertEquals(emptyList(), heard(spawned))
    }

    /** Rows of junk come in between a lock and the next piece, and make no sound of their own. */
    @Test
    fun junkIsSilentAndDoesNotHideTheSoundOfItsLock() {
        assertEquals(listOf<GameEvent>(locked), heard(locked, GameEvent.JunkAdded(5), spawned))
        assertEquals(listOf<GameEvent>(quad), heard(locked, quad, GameEvent.JunkAdded(1), spawned))
    }

    @Test
    fun aHoldIsHeard() {
        val held = GameEvent.Held(PieceType.I)
        assertEquals(listOf<GameEvent>(held), heard(held, spawned))
    }

    @Test
    fun aSpawnAloneIsSilent() {
        assertEquals(emptyList(), heard(spawned, GameEvent.BoardReset))
    }

    @Test
    fun resetForgetsWhatWasHeldBack() {
        picker.pick(locked)
        picker.reset()
        assertNull(picker.pick(spawned))
    }

    @Test
    fun movesAreHeardNoCloserThanTheGap() {
        assertEquals(GameEvent.Moved, picker.pick(GameEvent.Moved))
        time += MOVE_SOUND_GAP_MS - 1
        assertNull(picker.pick(GameEvent.Moved))
        time += 1
        assertEquals(GameEvent.Moved, picker.pick(GameEvent.Moved))
    }

    @Test
    fun rotationsAreNeverThinned() {
        picker.pick(GameEvent.Moved)
        assertEquals(GameEvent.Rotated, picker.pick(GameEvent.Rotated))
        assertEquals(GameEvent.Rotated, picker.pick(GameEvent.Rotated))
    }

    @Test
    fun aRealHardDropThatClearsFourRowsAndRaisesTheLevelMakesOneSound() {
        val game = Game(GameConfig(seed = seedStartingWith(PieceType.I)), quadWell())
        val events = game.start().events.toMutableList()
        // Nine lines first would be needed to level up, so this game starts one line short of it.
        val restored = Game.restore(game.save().copy(lines = 9))
        restored.resume()
        events += restored.tick(0, listOf(Input.RotateCw)).events
        repeat(COLUMNS) { events += restored.tick(0, listOf(Input.MoveLeftPressed, Input.MoveLeftReleased)).events }
        val drop = restored.tick(0, listOf(Input.HardDrop)).events

        assertTrue(drop.any { it is GameEvent.LinesCleared && it.rows.size == 4 }, "no quad: $drop")
        assertTrue(drop.any { it is GameEvent.LevelUp }, "no level up: $drop")
        val sound = drop.mapNotNull(picker::pick).single()
        assertTrue(sound is GameEvent.LinesCleared && sound.rows.size == 4, "not the quad: $sound")
    }

    @Test
    fun aRealDropThatReachesTheSprintGoalSoundsLikeAWin() {
        val config = GameConfig(seed = seedStartingWith(PieceType.I), mode = GameMode.SPRINT, sprintGoal = 1)
        val game = Game(config, Board.fromText("####....##"))
        game.start()
        repeat(COLUMNS) { game.tick(0, listOf(Input.MoveLeftPressed, Input.MoveLeftReleased)) }
        val toTheGap = List(4) { listOf(Input.MoveRightPressed, Input.MoveRightReleased) }.flatten()
        val drop = game.tick(0, toTheGap + Input.HardDrop).events

        assertTrue(drop.any { it is GameEvent.LinesCleared }, "no line cleared: $drop")
        val heard = drop.mapNotNull(picker::pick).filter { it != GameEvent.Moved }
        assertEquals(listOf<GameEvent>(GameEvent.GameOver(GameOverReason.GOAL_REACHED)), heard)
        assertEquals(soundLengthMs(levelUp), soundLengthMs(heard.single()))
    }

    @Test
    fun theFirstHoldOfARealGameMakesOneSound() {
        val game = Game(GameConfig(seed = 1L))
        game.start()
        val events = game.tick(0, listOf(Input.Hold)).events
        assertTrue(events.mapNotNull(picker::pick).single() is GameEvent.Held, "events: $events")
    }

    @Test
    fun softDroppingAPieceIsSilentUntilItLocks() {
        val game = Game(GameConfig(seed = 1L))
        game.start()
        val falling = game.tick(0, listOf(Input.SoftDropPressed)).events.toMutableList()
        val startY = checkNotNull(game.snapshot().active).y
        repeat(20) { falling += game.tick(16).events }

        assertTrue(checkNotNull(game.snapshot().active).y < startY - 3, "the piece did not soft drop")
        assertEquals(emptyList(), falling.mapNotNull(picker::pick))
    }

    @Test
    fun autoRepeatIsThinned() {
        val game = Game(GameConfig(seed = 1L, arrMs = 50, dasMs = 0))
        game.start()
        var moves = 0
        var heard = 0
        val events = game.tick(0, listOf(Input.MoveLeftPressed)).events.toMutableList()
        repeat(200) {
            events.forEach {
                if (it == GameEvent.Moved) moves++
                if (picker.pick(it) != null) heard++
            }
            events.clear()
            time += 1
            events += game.tick(1).events
        }
        assertTrue(moves >= 3, "moves: $moves")
        assertEquals((moves + 1) / 2, heard)
    }

    @Test
    fun soundLengthsMatchTheFiles() {
        val events = listOf(
            GameEvent.Moved to "move",
            GameEvent.Rotated to "rotate",
            locked to "lock",
            GameEvent.Held(PieceType.I) to "hold",
            single to "clear",
            quad to "clear4",
            levelUp to "levelup",
            over to "gameover",
        )
        for ((event, name) in events) {
            val dataBytes = File("src/main/res/raw/sfx_$name.wav").length() - WAV_HEADER_BYTES
            assertEquals(dataBytes * 1000 / WAV_BYTES_PER_SECOND, soundLengthMs(event), name)
        }
        assertEquals(0L, soundLengthMs(spawned))
    }

    /** The events that are heard out of [events], picked in order. */
    private fun heard(vararg events: GameEvent): List<GameEvent> = events.mapNotNull(picker::pick)

    private fun lines(count: Int) =
        GameEvent.LinesCleared(rows = List(count) { it }, points = 100, combo = 0, backToBack = false)

    private fun seedStartingWith(type: PieceType): Long = (1L..1_000L).first { seed ->
        Game(GameConfig(seed = seed)).also { it.start() }.snapshot().active?.type == type
    }

    /** Four full rows but for the leftmost column. */
    private fun quadWell(): Board = Board.fromText(List(4) { ".#########" }.joinToString("\n"))

    private companion object {
        const val COLUMNS = 10
        const val WAV_HEADER_BYTES = 44
        const val WAV_BYTES_PER_SECOND = 88_200
    }
}
