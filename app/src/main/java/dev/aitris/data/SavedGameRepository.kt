package dev.aitris.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameStats
import dev.aitris.engine.JunkState
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.engine.SavedGame
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

/**
 * Serializable mirror of [SavedGame] (ENGINE.md section 15). Enums are stored by name and the
 * engine types stay free of serialization annotations.
 */
@Serializable
internal data class SavedGameDto(
    val config: GameConfigDto,
    val boardText: String,
    val active: ActivePieceDto?,
    val hold: String?,
    val holdAvailable: Boolean,
    val preview: List<String>,
    val bagRemaining: List<String>,
    val rngState: Long,
    val score: Long,
    val lines: Int,
    val level: Int,
    val combo: Int,
    val backToBack: Boolean,
    val elapsedMs: Long,
    val gravityAccumulator: Double,
    val lowestY: Int,
    val lockTimerMs: Int,
    val lockResets: Int,
    val lastActionWasRotation: Boolean = false,
    val lastKickIndex: Int = 0,
    val stats: GameStatsDto = GameStatsDto(),
    val junk: JunkStateDto? = null,
) {
    /** Mirror of [GameConfig]. */
    @Serializable
    internal data class GameConfigDto(
        val seed: Long,
        val startLevel: Int,
        val dasMs: Int,
        val arrMs: Int,
        val lockDelayMs: Int,
        val maxLockResets: Int,
        val softDropFactor: Int,
        val previewSize: Int,
        val mode: String = "MARATHON",
        val sprintGoal: Int = 40,
        val cheeseGoal: Int = 100,
    )

    /** Mirror of [GameStats]. */
    @Serializable
    internal data class GameStatsDto(
        val pieces: Int = 0,
        val singles: Int = 0,
        val doubles: Int = 0,
        val triples: Int = 0,
        val quads: Int = 0,
    )

    /** Mirror of [JunkState]. */
    @Serializable
    internal data class JunkStateDto(val cleared: Int, val rngState: Long)

    /** Mirror of [ActivePiece]: [type] and [rotation] are enum names. */
    @Serializable
    internal data class ActivePieceDto(
        val type: String,
        val rotation: String,
        val x: Int,
        val y: Int,
    )
}

/** Converts a [SavedGame] to its serializable form. */
internal fun SavedGame.toDto(): SavedGameDto = SavedGameDto(
    config = SavedGameDto.GameConfigDto(
        seed = config.seed,
        startLevel = config.startLevel,
        dasMs = config.dasMs,
        arrMs = config.arrMs,
        lockDelayMs = config.lockDelayMs,
        maxLockResets = config.maxLockResets,
        softDropFactor = config.softDropFactor,
        previewSize = config.previewSize,
        mode = config.mode.name,
        sprintGoal = config.sprintGoal,
        cheeseGoal = config.cheeseGoal,
    ),
    boardText = boardText,
    active = active?.let { SavedGameDto.ActivePieceDto(it.type.name, it.rotation.name, it.x, it.y) },
    hold = hold?.name,
    holdAvailable = holdAvailable,
    preview = preview.map { it.name },
    bagRemaining = bagRemaining.map { it.name },
    rngState = rngState,
    score = score,
    lines = lines,
    level = level,
    combo = combo,
    backToBack = backToBack,
    elapsedMs = elapsedMs,
    gravityAccumulator = gravityAccumulator,
    lowestY = lowestY,
    lockTimerMs = lockTimerMs,
    lockResets = lockResets,
    lastActionWasRotation = lastActionWasRotation,
    lastKickIndex = lastKickIndex,
    stats = SavedGameDto.GameStatsDto(
        pieces = stats.pieces,
        singles = stats.singles,
        doubles = stats.doubles,
        triples = stats.triples,
        quads = stats.quads,
    ),
    junk = junk?.let { SavedGameDto.JunkStateDto(it.cleared, it.rngState) },
)

/**
 * Converts back to a [SavedGame].
 *
 * @throws IllegalArgumentException if an enum name is unknown.
 */
internal fun SavedGameDto.toSavedGame(): SavedGame = SavedGame(
    config = GameConfig(
        seed = config.seed,
        startLevel = config.startLevel,
        dasMs = config.dasMs,
        arrMs = config.arrMs,
        lockDelayMs = config.lockDelayMs,
        maxLockResets = config.maxLockResets,
        softDropFactor = config.softDropFactor,
        previewSize = config.previewSize,
        mode = GameMode.valueOf(config.mode),
        sprintGoal = config.sprintGoal,
        cheeseGoal = config.cheeseGoal,
    ),
    boardText = boardText,
    active = active?.let { ActivePiece(PieceType.valueOf(it.type), Rotation.valueOf(it.rotation), it.x, it.y) },
    hold = hold?.let { PieceType.valueOf(it) },
    holdAvailable = holdAvailable,
    preview = preview.map { PieceType.valueOf(it) },
    bagRemaining = bagRemaining.map { PieceType.valueOf(it) },
    rngState = rngState,
    score = score,
    lines = lines,
    level = level,
    combo = combo,
    backToBack = backToBack,
    elapsedMs = elapsedMs,
    gravityAccumulator = gravityAccumulator,
    lowestY = lowestY,
    lockTimerMs = lockTimerMs,
    lockResets = lockResets,
    lastActionWasRotation = lastActionWasRotation,
    lastKickIndex = lastKickIndex,
    stats = GameStats(
        pieces = stats.pieces,
        singles = stats.singles,
        doubles = stats.doubles,
        triples = stats.triples,
        quads = stats.quads,
    ),
    junk = junk?.let { JunkState(it.cleared, it.rngState) },
)

/**
 * Parses a stored saved-game value. Returns null for null, blank or unparseable text, and for
 * values the engine rejects (unknown enum names, a board that does not parse, an invalid
 * config or preview). The engine check runs [Game.restore], the only place the engine validates
 * the board text and the config.
 */
internal fun decodeSavedGame(text: String?): SavedGame? {
    if (text.isNullOrBlank()) return null
    return try {
        val saved = json.decodeFromString<SavedGameDto>(text).toSavedGame()
        Game.restore(saved)
        saved
    } catch (e: IllegalArgumentException) {
        null
    }
}

/**
 * Stores the single saved game in the `saved_game` preference as JSON (ENGINE.md section 15,
 * APP.md section 10).
 */
class SavedGameRepository(private val dataStore: DataStore<Preferences>) : SavedGameStore {

    /** The stored preferences; a file that cannot be read counts as empty (APP.md section 10). */
    private val readable: Flow<Preferences> = dataStore.data.catch { cause ->
        if (cause is IOException) emit(emptyPreferences()) else throw cause
    }

    override val hasSavedGame: Flow<Boolean> = readable.map { decodeSavedGame(it.savedGameText()) != null }

    override suspend fun save(game: SavedGame) {
        val text = json.encodeToString(SavedGameDto.serializer(), game.toDto())
        dataStore.edit { it[SAVED_GAME_KEY] = text }
    }

    override suspend fun load(): SavedGame? = decodeSavedGame(readable.first().savedGameText())

    override suspend fun clear() {
        dataStore.edit { it.remove(SAVED_GAME_KEY) }
    }

    /** The stored text, or null when the value under the key has another type (APP.md section 10). */
    private fun Preferences.savedGameText(): String? = try {
        this[SAVED_GAME_KEY]
    } catch (e: ClassCastException) {
        null
    }

    private companion object {
        val SAVED_GAME_KEY = stringPreferencesKey("saved_game")
    }
}
