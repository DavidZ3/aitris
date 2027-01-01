package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Block
import dev.aitris.engine.Board
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameStats
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.JunkState
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.engine.SavedGame
import dev.aitris.engine.TSpinKind
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SavedGameRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }

    private fun encode(game: SavedGame): String = json.encodeToString(game.toDto())

    /**
     * A PAUSED game after two hard drops, a hold and a little elapsed time: a locked board,
     * a used hold and a score. Built with the real engine rules.
     */
    private fun playedGame(): Game {
        val game = Game(GameConfig(seed = 42))
        game.start()
        game.tick(1, listOf(Input.HardDrop))
        game.tick(1, listOf(Input.HardDrop))
        game.tick(1, listOf(Input.Hold))
        game.tick(200)
        game.pause()
        return game
    }

    /**
     * A state that [Game.save] can produce: a board with gaps and no complete rows, and a T piece
     * resting on the stack with its lock timer running. Every field is non-default, and no two
     * numeric fields share a value, so swapped or copied fields are detected.
     */
    private fun richSaved(): SavedGame {
        val board = Board.fromText(
            """
            ......L...
            ZZZ.ZZZ...
            JJJJ.JJJ..
            OOOOOOO.OO
            IIIIIIIII.
            SSSSS.SSSS
            ZZZZZ.ZZZZ
            """.trimIndent(),
        ).toText(rows = Board.HEIGHT)
        return SavedGame(
            config = GameConfig(
                seed = 11L,
                startLevel = 2,
                dasMs = 120,
                arrMs = 30,
                lockDelayMs = 400,
                maxLockResets = 9,
                softDropFactor = 15,
                previewSize = 3,
            ),
            boardText = board,
            active = ActivePiece(PieceType.T, Rotation.RIGHT, 5, 7),
            hold = PieceType.S,
            holdAvailable = false,
            preview = listOf(PieceType.O, PieceType.Z, PieceType.J),
            bagRemaining = listOf(PieceType.L, PieceType.I),
            rngState = 123_456_789L,
            score = 12_345L,
            lines = 23,
            level = 4,
            combo = 8,
            backToBack = true,
            elapsedMs = 98_765L,
            gravityAccumulator = 0.625,
            lowestY = 6,
            lockTimerMs = 250,
            lockResets = 1,
            lastActionWasRotation = true,
            lastKickIndex = 3,
            stats = GameStats(pieces = 5, singles = 4, doubles = 3, triples = 2, quads = 1),
        )
    }

    /**
     * Timed input script for both games in the behavioural tests: 60 ticks of moves, rotations and
     * soft drop, with a hard drop every 12 ticks (five in total, so the game stays PLAYING).
     */
    private val script: List<Pair<Long, List<Input>>> = List(60) { i ->
        val inputs = when (i % 12) {
            0 -> listOf(Input.RotateCw)
            1 -> listOf(Input.MoveLeftPressed, Input.MoveLeftReleased)
            2 -> listOf(Input.MoveRightPressed, Input.MoveRightReleased)
            3 -> listOf(Input.SoftDropPressed)
            4 -> listOf(Input.SoftDropReleased, Input.RotateCcw)
            5 -> listOf(Input.HardDrop)
            else -> emptyList()
        }
        50L to inputs
    }

    /** Ticks both games through [script] and asserts every tick result matches. Returns all events seen. */
    private fun assertSameTicks(expected: Game, actual: Game): List<GameEvent> {
        expected.resume()
        actual.resume()
        val events = mutableListOf<GameEvent>()
        for ((dt, inputs) in script) {
            val a = expected.tick(dt, inputs)
            val b = actual.tick(dt, inputs)
            assertEquals(a, b)
            events += a.events
        }
        return events
    }

    private fun TestScope.newStore(): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = backgroundScope,
        produceFile = { File(folder.root, "test.preferences_pb") },
    )

    @Test
    fun playedGameRoundTripsThroughJsonUnchanged() {
        val saved = playedGame().save()
        assertTrue(saved.score > 0, "two hard drops should score")
        assertTrue(saved.boardText.any { it.isLetter() }, "the hard drops should leave a locked piece")
        assertEquals(saved, decodeSavedGame(encode(saved)))
    }

    @Test
    fun aDailyGameRoundTripsWithItsDayAndMode() {
        val game = Game(GameConfig(seed = 20816L, mode = GameMode.DAILY))
        game.start()
        game.tick(16, listOf(Input.HardDrop))
        val saved = game.save()

        val decoded = assertNotNull(decodeSavedGame(encode(saved)))

        assertEquals(saved, decoded)
        assertEquals(GameConfig(seed = 20816L, mode = GameMode.DAILY), decoded.config)
        assertEquals(GameMode.DAILY, Game.restore(decoded).snapshot().mode)
    }

    @Test
    fun richSavedGameRoundTripsWithEveryFieldNonDefault() {
        val saved = richSaved()
        assertTrue(saved.combo > 0 && saved.level > 1 && saved.backToBack && !saved.holdAvailable)
        assertTrue(saved.boardText.lines().none { row -> row.none { it == '.' } }, "a saved board has no complete rows")
        assertNotNull(saved.hold)
        assertNotNull(saved.active)
        assertEquals(saved, decodeSavedGame(encode(saved)))
    }

    @Test
    fun savedAfterARotationThenDecodedLocksWithTheSameTSpinAsTheOriginal() {
        val seed = (1L..500L).first { Game(GameConfig(seed = it)).start().snapshot.active?.type == PieceType.T }
        val board = Board.fromText("...#......\n..........\n...#.#....")
        val original = Game(GameConfig(seed = seed), board)
        original.start()
        original.tick(0, listOf(Input.RotateCw))
        original.tick(900, listOf(Input.SoftDropPressed))
        original.tick(0, listOf(Input.SoftDropReleased, Input.RotateCcw, Input.RotateCw))
        original.pause()
        val saved = original.save()
        assertTrue(saved.lastActionWasRotation)
        val restored = Game.restore(assertNotNull(decodeSavedGame(encode(saved))))
        original.resume()
        restored.resume()

        val expected = original.tick(0, listOf(Input.HardDrop))
        val actual = restored.tick(0, listOf(Input.HardDrop))

        assertEquals(listOf(GameEvent.TSpin(TSpinKind.MINI, 0)), expected.events.filterIsInstance<GameEvent.TSpin>())
        assertEquals(expected, actual)
    }

    @Test
    fun defaultTSpinStateIsLeftOutOfTheEncodedJson() {
        val text = encode(richSaved().copy(lastActionWasRotation = false, lastKickIndex = 0))
        assertTrue("lastActionWasRotation" !in text && "lastKickIndex" !in text)
    }

    @Test
    fun dtoMappingAloneRoundTripsEveryField() {
        val saved = richSaved()
        assertEquals(saved, saved.toDto().toSavedGame())
    }

    @Test
    fun gameRestoredFromDecodedJsonContinuesLikeTheOriginal() {
        val original = playedGame()
        val saved = original.save()
        val restored = Game.restore(assertNotNull(decodeSavedGame(encode(saved))))

        val events = assertSameTicks(original, restored)

        assertEquals(GameStatus.PLAYING, original.status, "the script should not end the game")
        assertTrue(events.any { it is GameEvent.HardDropped }, "the script should hard drop")
    }

    @Test
    fun richSavedGameDecodedFromJsonContinuesLikeDirectRestore() {
        val direct = Game.restore(richSaved())
        val decoded = Game.restore(assertNotNull(decodeSavedGame(encode(richSaved()))))

        val events = assertSameTicks(direct, decoded)

        assertEquals(GameStatus.PLAYING, direct.status, "the script should not end the game")
        assertTrue(events.any { it is GameEvent.HardDropped }, "the script should hard drop")
        assertTrue(events.any { it is GameEvent.Rotated }, "the script should rotate")
    }

    @Test
    fun decodeReturnsNullForNullBlankAndUnparseableText() {
        assertNull(decodeSavedGame(null))
        assertNull(decodeSavedGame(""))
        assertNull(decodeSavedGame("   "))
        assertNull(decodeSavedGame("garbage"))
        assertNull(decodeSavedGame("{"))
    }

    @Test
    fun decodeReturnsNullForUnknownActivePieceType() {
        val dto = richSaved().toDto()
        val bad = dto.copy(active = dto.active!!.copy(type = "X"))
        assertNull(decodeSavedGame(json.encodeToString(bad)))
    }

    @Test
    fun decodeReturnsNullForBoardTextTheEngineRejects() {
        val dto = richSaved().toDto()
        val bad = dto.copy(boardText = dto.boardText.replaceFirst('.', '?'))
        assertNull(decodeSavedGame(json.encodeToString(bad)))
    }

    @Test
    fun decodeReturnsNullForPreviewSizeTheEngineRejects() {
        val dto = richSaved().toDto()
        val bad = dto.copy(config = dto.config.copy(previewSize = 0))
        assertNull(decodeSavedGame(json.encodeToString(bad)))
    }

    @Test
    fun decodeReturnsNullForEmptyPreview() {
        val dto = richSaved().toDto()
        val bad = dto.copy(preview = emptyList())
        assertNull(decodeSavedGame(json.encodeToString(bad)))
    }

    @Test
    fun decodeIgnoresUnknownKeys() {
        val withExtra = encode(richSaved()).replaceFirst("{", "{\"futureField\":123,")
        assertEquals(richSaved(), decodeSavedGame(withExtra))
    }

    @Test
    fun freshStoreHasNoSavedGame() = runTest {
        val repository = SavedGameRepository(newStore())
        assertFalse(repository.hasSavedGame.first())
        assertNull(repository.load())
    }

    @Test
    fun saveWritesJsonUnderSavedGameKeyAndLoadReturnsIt() = runTest {
        val store = newStore()
        val repository = SavedGameRepository(store)
        val saved = richSaved()

        repository.save(saved)

        assertTrue(repository.hasSavedGame.first())
        assertEquals(saved, repository.load())
        val raw = store.data.first()[stringPreferencesKey("saved_game")]
        assertEquals(saved, decodeSavedGame(raw))
    }

    @Test
    fun saveReplacesThePreviousSavedGame() = runTest {
        val repository = SavedGameRepository(newStore())
        repository.save(playedGame().save())
        repository.save(richSaved())
        assertEquals(richSaved(), repository.load())
    }

    @Test
    fun clearRemovesTheSavedGame() = runTest {
        val store = newStore()
        val repository = SavedGameRepository(store)
        repository.save(richSaved())

        repository.clear()

        assertNull(store.data.first()[stringPreferencesKey("saved_game")], "the key should be removed, not blanked")
        assertFalse(repository.hasSavedGame.first())
        assertNull(repository.load())
    }

    @Test
    fun valueOfWrongTypeUnderSavedGameKeyCountsAsNoSavedGame() = runTest {
        val store = newStore()
        store.edit { it[intPreferencesKey("saved_game")] = 5 }
        val repository = SavedGameRepository(store)

        assertFalse(repository.hasSavedGame.first())
        assertNull(repository.load())
    }

    @Test
    fun unreadableFileCountsAsNoSavedGame() = runTest {
        val unreadable = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("disk unreadable") }

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                throw IOException("disk unreadable")
        }
        val repository = SavedGameRepository(unreadable)

        assertFalse(repository.hasSavedGame.first())
        assertNull(repository.load())
    }

    @Test
    fun unexpectedReadFailureIsNotSwallowed() = runTest {
        val broken = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IllegalStateException("broken store") }

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                throw IllegalStateException("broken store")
        }
        val repository = SavedGameRepository(broken)

        assertFailsWith<IllegalStateException> { repository.hasSavedGame.first() }
        assertFailsWith<IllegalStateException> { repository.load() }
    }

    @Test
    fun corruptFileOnDiskCountsAsNoSavedGame() = runTest {
        File(folder.root, "test.preferences_pb").writeBytes(byteArrayOf(0x7f, 0x00, 0x13, 0x55, 0x01))
        val repository = SavedGameRepository(newStore())

        assertFalse(repository.hasSavedGame.first())
        assertNull(repository.load())
    }

    @Test
    fun garbageUnderSavedGameKeyCountsAsNoSavedGame() = runTest {
        val store = newStore()
        store.edit { it[stringPreferencesKey("saved_game")] = "garbage" }
        val repository = SavedGameRepository(store)

        assertFalse(repository.hasSavedGame.first())
        assertNull(repository.load())
    }

    /** The 40 lines of [richSaved]'s board, top row first, written out for the golden JSON. */
    private fun richBoardJsonLiteral(): String =
        (List(33) { ".........." } + listOf("......L...", "ZZZ.ZZZ...", "JJJJ.JJJ..", "OOOOOOO.OO", "IIIIIIIII.", "SSSSS.SSSS", "ZZZZZ.ZZZZ"))
            .joinToString("\\n")

    /**
     * The on-disk format written before T-spins existed (no `lastActionWasRotation` or `lastKickIndex`),
     * spelled out by hand. If a DTO field is renamed this stops decoding and the test fails, instead of
     * silently dropping every save.
     */
    private fun goldenJson(): String = """
        {
          "config": {
            "seed": 11, "startLevel": 2, "dasMs": 120, "arrMs": 30, "lockDelayMs": 400,
            "maxLockResets": 9, "softDropFactor": 15, "previewSize": 3
          },
          "boardText": "${richBoardJsonLiteral()}",
          "active": {"type": "T", "rotation": "RIGHT", "x": 5, "y": 7},
          "hold": "S",
          "holdAvailable": false,
          "preview": ["O", "Z", "J"],
          "bagRemaining": ["L", "I"],
          "rngState": 123456789,
          "score": 12345,
          "lines": 23,
          "level": 4,
          "combo": 8,
          "backToBack": true,
          "elapsedMs": 98765,
          "gravityAccumulator": 0.625,
          "lowestY": 6,
          "lockTimerMs": 250,
          "lockResets": 1,
          "stats": {"pieces": 5, "singles": 4, "doubles": 3, "triples": 2, "quads": 1}
        }
    """.trimIndent()

    @Test
    fun goldenJsonWrittenBeforeTSpinsDecodesToNoRotationAndKickZero() {
        assertFalse("lastActionWasRotation" in goldenJson() || "lastKickIndex" in goldenJson())

        val decoded = assertNotNull(decodeSavedGame(goldenJson()))

        assertEquals(false, decoded.lastActionWasRotation)
        assertEquals(0, decoded.lastKickIndex)
        assertEquals(richSaved().copy(lastActionWasRotation = false, lastKickIndex = 0), decoded)
    }

    @Test
    fun goldenJsonWithTheTSpinKeysDecodesThem() {
        val withKeys = goldenJson().replaceFirst("{", "{\"lastActionWasRotation\": true, \"lastKickIndex\": 3,")

        assertEquals(richSaved(), decodeSavedGame(withKeys))
    }

    @Test
    fun goldenJsonWithActiveSetToNullIsRejected() {
        val noActive = goldenJson().replace(Regex("\"active\": \\{[^}]*\\}"), "\"active\": null")
        assertNull(decodeSavedGame(noActive))
    }

    @Test
    fun encodedJsonHasExactlyTheSchemaKeys() {
        val root = Json.parseToJsonElement(encode(richSaved())).jsonObject

        assertEquals(
            setOf(
                "config", "boardText", "active", "hold", "holdAvailable", "preview", "bagRemaining",
                "rngState", "score", "lines", "level", "combo", "backToBack", "elapsedMs",
                "gravityAccumulator", "lowestY", "lockTimerMs", "lockResets", "lastActionWasRotation", "lastKickIndex",
                "stats",
            ),
            root.keys,
        )
        assertEquals(
            setOf(
                "seed", "startLevel", "dasMs", "arrMs", "lockDelayMs", "maxLockResets", "softDropFactor",
                "previewSize",
            ),
            root.getValue("config").jsonObject.keys,
        )
        val stats = root.getValue("stats").jsonObject
        assertEquals(
            mapOf("pieces" to "5", "singles" to "4", "doubles" to "3", "triples" to "2", "quads" to "1"),
            stats.mapValues { it.value.jsonPrimitive.content },
        )
        val active: JsonObject = root.getValue("active").jsonObject
        assertEquals(setOf("type", "rotation", "x", "y"), active.keys)
        assertEquals("T", active.getValue("type").jsonPrimitive.content)
        assertEquals("RIGHT", active.getValue("rotation").jsonPrimitive.content)
        assertEquals("S", root.getValue("hold").jsonPrimitive.content)
        assertEquals("true", root.getValue("lastActionWasRotation").jsonPrimitive.content)
        assertEquals("3", root.getValue("lastKickIndex").jsonPrimitive.content)
        val preview: JsonArray = root.getValue("preview").jsonArray
        assertEquals(listOf("O", "Z", "J"), preview.map { it.jsonPrimitive.content })
        assertEquals(listOf("L", "I"), root.getValue("bagRemaining").jsonArray.map { it.jsonPrimitive.content })
    }

    private fun assertDecodeRejects(change: (SavedGameDto) -> SavedGameDto) {
        assertNull(decodeSavedGame(json.encodeToString(change(richSaved().toDto()))))
    }

    @Test
    fun decodeRejectsAPlayingGameWithNoActivePiece() = assertDecodeRejects { it.copy(active = null) }

    @Test
    fun decodeRejectsAnActivePieceOutsideTheBoard() =
        assertDecodeRejects { it.copy(active = it.active!!.copy(x = -5)) }

    @Test
    fun decodeRejectsAnActivePieceOverlappingTheBoard() {
        val dto = richSaved().toDto()
        val piece = dto.active!!
        // The T piece is RIGHT with its box origin at (5, 7). Fill its first cell, (6, 7).
        val cell = richSaved().active!!.cells().first()
        val lines = dto.boardText.lines().toMutableList()
        val row = Board.HEIGHT - 1 - cell.y
        lines[row] = lines[row].replaceRange(cell.x, cell.x + 1, "I")
        assertNull(decodeSavedGame(json.encodeToString(dto.copy(boardText = lines.joinToString("\n"), active = piece))))
    }

    /** The board text of [richSaved] with [rows] written over its bottom rows, the last one at y = 0. */
    private fun boardWithBottomRows(rows: List<String>): String =
        (richSaved().boardText.lines().dropLast(rows.size) + rows).joinToString("\n")

    @Test
    fun decodeRejectsFiveFullRows() =
        assertDecodeRejects { it.copy(boardText = boardWithBottomRows(List(5) { "IIIIIIIIII" })) }

    @Test
    fun decodeRejectsFourFullRowsAndARowThePieceWouldComplete() = assertDecodeRejects {
        it.copy(
            boardText = boardWithBottomRows(List(4) { "IIIIIIIIII" } + "III....III"),
            active = SavedGameDto.ActivePieceDto("I", "SPAWN", 3, 10),
        )
    }

    @Test
    fun decodeRejectsAPreviewSizeOutsideOneToOneHundred() {
        for (size in listOf(0, 101, Int.MAX_VALUE)) {
            assertDecodeRejects { it.copy(config = it.config.copy(previewSize = size)) }
        }
    }

    @Test
    fun decodeAcceptsPreviewSizesOneAndOneHundred() {
        for (size in listOf(1, 100)) {
            val dto = richSaved().toDto()
            val changed = dto.copy(config = dto.config.copy(previewSize = size))
            assertNotNull(decodeSavedGame(json.encodeToString(changed)), "previewSize $size")
        }
    }

    @Test
    fun decodeRejectsAStartLevelBelowOne() =
        assertDecodeRejects { it.copy(config = it.config.copy(startLevel = 0)) }

    @Test
    fun decodeRejectsALockTimerPastTheLockDelay() =
        assertDecodeRejects { it.copy(lockTimerMs = it.config.lockDelayMs + 1) }

    @Test
    fun decodeRejectsALevelBelowOne() = assertDecodeRejects { it.copy(level = 0) }

    @Test
    fun decodeRejectsNegativeLines() = assertDecodeRejects { it.copy(lines = -1) }

    @Test
    fun decodeRejectsNegativeScore() = assertDecodeRejects { it.copy(score = -1) }

    @Test
    fun decodeRejectsAComboBelowMinusOne() = assertDecodeRejects { it.copy(combo = -2) }

    @Test
    fun decodeRejectsNegativeLockResets() = assertDecodeRejects { it.copy(lockResets = -1) }

    @Test
    fun decodeRejectsANegativeLockTimer() = assertDecodeRejects { it.copy(lockTimerMs = -1) }

    @Test
    fun decodeRejectsANegativeGravityAccumulator() = assertDecodeRejects { it.copy(gravityAccumulator = -0.1) }

    @Test
    fun decodeRejectsNaNGravityAccumulator() {
        val nan = encode(richSaved()).replace("0.625", "NaN")
        assertNull(decodeSavedGame(nan))
    }

    @Test
    fun decodeRejectsNegativeElapsedTime() = assertDecodeRejects { it.copy(elapsedMs = -1) }

    @Test
    fun decodeRejectsAKickIndexOutsideZeroToFour() {
        assertDecodeRejects { it.copy(lastKickIndex = -1) }
        assertDecodeRejects { it.copy(lastKickIndex = 5) }
    }

    @Test
    fun decodeAcceptsKickIndexesZeroAndFour() {
        for (index in listOf(0, 4)) {
            val changed = richSaved().toDto().copy(lastKickIndex = index)
            assertEquals(index, assertNotNull(decodeSavedGame(json.encodeToString(changed))).lastKickIndex)
        }
    }

    @Test
    fun decodeRejectsAnUnknownRotationName() =
        assertDecodeRejects { it.copy(active = it.active!!.copy(rotation = "UP")) }

    @Test
    fun decodeRejectsABagWithADuplicate() =
        assertDecodeRejects { it.copy(bagRemaining = listOf("L", "L")) }

    @Test
    fun decodeAcceptsEveryRangedFieldAtItsLimit() {
        val atLimits = richSaved().toDto().copy(
            level = 1, lines = 0, score = 0, combo = -1, lockResets = 0, lockTimerMs = 0,
            gravityAccumulator = 0.0, elapsedMs = 0,
        )
        assertNotNull(decodeSavedGame(json.encodeToString(atLimits)))
    }

    @Test
    fun savedGameWithEveryEngineLimitStillRestores() {
        val allTypes = PieceType.entries
        assertEquals(7, allTypes.size)
        for (previewSize in listOf(1, 7)) {
            for (bag in listOf(emptyList(), allTypes)) {
                val saved = richSaved().copy(
                    config = richSaved().config.copy(previewSize = previewSize),
                    preview = allTypes.take(previewSize),
                    bagRemaining = bag,
                )
                val decoded = assertNotNull(decodeSavedGame(encode(saved)), "preview $previewSize, bag ${bag.size}")
                assertEquals(saved, decoded)
                val game = Game.restore(decoded)
                assertEquals(previewSize, game.snapshot().next.size)
                game.resume()
                game.tick(2000, listOf(Input.HardDrop))
            }
        }
    }

    /** A PAUSED Sprint game one quad short of a goal that is not the default, after two earlier lines. */
    private fun sprintGame(): Game {
        val rows = List(2) { "####..####" } + List(4) { "#########." }
        val config = GameConfig(seed = 42, mode = GameMode.SPRINT, sprintGoal = 6)
        val game = Game(config, Board.fromText(rows.joinToString("\n")))
        game.start()
        game.tick(300, listOf(Input.Hold, Input.HardDrop, Input.Hold))
        game.pause()
        return game
    }

    @Test
    fun sprintGameRestoredFromDecodedJsonStillEndsAtItsGoal() {
        val original = sprintGame()
        val saved = original.save()
        val decoded = assertNotNull(decodeSavedGame(encode(saved)))
        assertEquals(saved, decoded)
        val restored = Game.restore(decoded)
        original.resume()
        restored.resume()
        val move = listOf(Input.MoveRightPressed, Input.MoveRightReleased)
        val quad = listOf(Input.RotateCw) + move + move + move + move + Input.HardDrop

        val expected = original.tick(0, quad)
        val actual = restored.tick(0, quad)

        assertEquals(GameEvent.GameOver(GameOverReason.GOAL_REACHED), actual.events.last())
        assertEquals(expected, actual)
    }

    /** Hard drops without steering until a Zen game has cleared its board [resets] times; returns the drops. */
    private fun dropUntilReset(game: Game, resets: Int): Int {
        var drops = 0
        var seen = 0
        while (seen < resets) {
            seen += game.tick(0, listOf(Input.HardDrop)).events.count { it == GameEvent.BoardReset }
            drops++
            check(drops < 200) { "no board reset" }
        }
        return drops
    }

    @Test
    fun zenGameThatHasResetRestoredFromDecodedJsonContinuesLikeTheOriginal() {
        val config = GameConfig(seed = 42, mode = GameMode.ZEN)
        val dropsToSecondReset = dropUntilReset(Game(config).also { it.start() }, resets = 2)
        // Saved after the first reset and one drop short of the second, so the script resets again.
        val original = Game(config)
        original.start()
        repeat(dropsToSecondReset - 1) { original.tick(0, listOf(Input.HardDrop)) }
        original.pause()
        val saved = original.save()
        val decoded = assertNotNull(decodeSavedGame(encode(saved)))
        assertEquals(saved, decoded)

        val events = assertSameTicks(original, Game.restore(decoded))

        assertTrue(GameEvent.BoardReset in events, "the script should clear the board")
        assertEquals(GameStatus.PLAYING, original.status)
    }

    @Test
    fun encodedSprintConfigHasTheModeAndGoalKeys() {
        val root = Json.parseToJsonElement(encode(sprintGame().save())).jsonObject
        val config = root.getValue("config").jsonObject

        assertEquals(
            setOf(
                "seed", "startLevel", "dasMs", "arrMs", "lockDelayMs", "maxLockResets", "softDropFactor",
                "previewSize", "mode", "sprintGoal",
            ),
            config.keys,
        )
        assertEquals("SPRINT", config.getValue("mode").jsonPrimitive.content)
        assertEquals("6", config.getValue("sprintGoal").jsonPrimitive.content)
    }

    @Test
    fun goldenJsonWrittenBeforeGameModesDecodesAsAMarathonWithTheDefaultGoal() {
        assertFalse("\"mode\"" in goldenJson() || "sprintGoal" in goldenJson())

        val decoded = assertNotNull(decodeSavedGame(goldenJson()))

        assertEquals(GameMode.MARATHON, decoded.config.mode)
        assertEquals(40, decoded.config.sprintGoal)
    }

    @Test
    fun goldenJsonWithTheModeKeysDecodesThem() {
        val withKeys = goldenJson().replaceFirst("\"seed\": 11,", "\"seed\": 11, \"mode\": \"SPRINT\", \"sprintGoal\": 30,")

        val decoded = assertNotNull(decodeSavedGame(withKeys))

        assertEquals(GameMode.SPRINT, decoded.config.mode)
        assertEquals(30, decoded.config.sprintGoal)
    }

    @Test
    fun decodeRejectsAModeTheEngineRefusesOrDoesNotKnow() {
        assertDecodeRejects { it.copy(config = it.config.copy(mode = "BLITZ")) }
    }

    @Test
    fun aStoredSaveWithASprintGoalOfZeroCountsAsNoSavedGame() = runTest {
        val stored = goldenJson().replaceFirst("\"seed\": 11,", "\"seed\": 11, \"mode\": \"SPRINT\", \"sprintGoal\": 0,")
        val store = newStore()
        store.edit { it[stringPreferencesKey("saved_game")] = stored }
        val repository = SavedGameRepository(store)

        assertNull(decodeSavedGame(stored))
        assertFalse(repository.hasSavedGame.first())
        assertNull(repository.load())
    }

    /**
     * A PAUSED Cheese game with a goal that is not the default, after one cleared junk row: seed 42 has its top
     * hole in column 5, where the upright I falls in.
     */
    private fun cheeseGame(): Game {
        val game = Game(GameConfig(seed = 42, mode = GameMode.CHEESE, cheeseGoal = 20))
        game.start()
        game.tick(300, listOf(Input.RotateCw, Input.HardDrop))
        game.pause()
        return game
    }

    @Test
    fun cheeseGameRestoredFromDecodedJsonGetsTheSameJunkAsTheOriginal() {
        val original = cheeseGame()
        val saved = original.save()
        val decoded = assertNotNull(decodeSavedGame(encode(saved)))
        assertEquals(saved, decoded)
        assertEquals(19, Game.restore(decoded).snapshot().linesLeft)

        val events = assertSameTicks(original, Game.restore(decoded))

        assertTrue(events.any { it is GameEvent.JunkAdded }, "the script should bring in junk")
    }

    @Test
    fun encodedCheeseGameHasTheGoalAndTheJunkKeys() {
        val root = Json.parseToJsonElement(encode(cheeseGame().save())).jsonObject

        val config = root.getValue("config").jsonObject
        assertEquals("CHEESE", config.getValue("mode").jsonPrimitive.content)
        assertEquals("20", config.getValue("cheeseGoal").jsonPrimitive.content)
        assertEquals(
            // The state after nine holes of seed 42 (ENGINE.md section 17.1).
            mapOf("cleared" to "1", "rngState" to "-402872121668088806"),
            root.getValue("junk").jsonObject.mapValues { it.value.jsonPrimitive.content },
        )
    }

    /** The on-disk format of the junk, spelled out by hand: a renamed key or another letter would lose the save. */
    @Test
    fun goldenJsonOfACheeseGameDecodes() {
        val rows = List(38) { ".........." } + "XXXXX.XXXX" + "XX.XXXXXXX"
        val golden = goldenJson()
            .replace(richBoardJsonLiteral(), rows.joinToString("\\n"))
            .replaceFirst("\"seed\": 11,", "\"seed\": 11, \"mode\": \"CHEESE\", \"cheeseGoal\": 30,")
            .replaceFirst("{", "{\"junk\": {\"cleared\": 28, \"rngState\": -7},")

        val decoded = assertNotNull(decodeSavedGame(golden))

        assertEquals(GameMode.CHEESE, decoded.config.mode)
        assertEquals(30, decoded.config.cheeseGoal)
        assertEquals(JunkState(cleared = 28, rngState = -7L), decoded.junk)
        assertEquals(Block.Junk, Game.restore(decoded).snapshot().board[0, 0])
    }

    @Test
    fun goldenJsonWrittenBeforeCheeseDecodesWithoutJunk() {
        assertFalse("junk" in goldenJson() || "cheeseGoal" in goldenJson())

        val decoded = assertNotNull(decodeSavedGame(goldenJson()))

        assertNull(decoded.junk)
        assertEquals(100, decoded.config.cheeseGoal)
    }

    @Test
    fun aCheeseGameWithoutItsJunkCountsAsNoSavedGame() {
        val dto = cheeseGame().save().toDto()

        assertNotNull(decodeSavedGame(json.encodeToString(dto)))
        assertNull(decodeSavedGame(json.encodeToString(dto.copy(junk = null))))
    }

    @Test
    fun goldenJsonWrittenBeforeStatsDecodesWithEveryCounterZero() {
        val old = goldenJson().replace(Regex(",\\s*\"stats\": \\{[^}]*\\}"), "")
        assertFalse("stats" in old)

        val decoded = assertNotNull(decodeSavedGame(old))

        assertEquals(GameStats(0, 0, 0, 0, 0), decoded.stats)
        assertEquals(23, decoded.lines)
    }

    @Test
    fun decodeRejectsEachNegativeStatsCounter() {
        assertDecodeRejects { it.copy(stats = it.stats.copy(pieces = -1)) }
        assertDecodeRejects { it.copy(stats = it.stats.copy(singles = -1)) }
        assertDecodeRejects { it.copy(stats = it.stats.copy(doubles = -1)) }
        assertDecodeRejects { it.copy(stats = it.stats.copy(triples = -1)) }
        assertDecodeRejects { it.copy(stats = it.stats.copy(quads = -1)) }
    }
}
