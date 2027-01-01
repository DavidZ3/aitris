package dev.aitris.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.aitris.input.SwipeSensitivity
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsTest {

    private val removedScheme = stringPreferencesKey("control_scheme")
    private val haptics = booleanPreferencesKey("haptics")
    private val sound = booleanPreferencesKey("sound")
    private val music = booleanPreferencesKey("music")
    private val ghost = booleanPreferencesKey("ghost")
    private val theme = stringPreferencesKey("theme")
    private val sensitivity = stringPreferencesKey("swipe_sensitivity")
    private val startLevel = intPreferencesKey("start_level")

    @Test
    fun emptyPreferencesGiveDefaultSettings() {
        assertEquals(GameSettings(), mutablePreferencesOf().toGameSettings())
    }

    @Test
    fun defaultsMatchSpecSection10() {
        val settings = mutablePreferencesOf().toGameSettings()
        assertEquals(true, settings.haptics)
        assertEquals(true, settings.sound)
        assertEquals(true, settings.music)
        assertEquals(true, settings.ghost)
        assertEquals(SwipeSensitivity.NORMAL, settings.swipeSensitivity)
        assertEquals(1, settings.startLevel)
    }

    @Test
    fun storedValueOfTheRemovedSchemeSettingIsIgnored() {
        for (stored in listOf("BUTTONS", "GESTURES", "nonsense")) {
            val settings = preferencesOf(removedScheme to stored, sound to false).toGameSettings()
            assertEquals(GameSettings(sound = false), settings)
        }
        val wrongType = preferencesOf(intPreferencesKey("control_scheme") to 1, ghost to false)
        assertEquals(GameSettings(ghost = false), wrongType.toGameSettings())
    }

    @Test
    fun storedThemeOfTheRemovedSettingIsIgnored() {
        assertEquals(GameSettings(), preferencesOf(theme to "PAPER").toGameSettings())
        assertEquals(GameSettings(), preferencesOf(theme to "nonsense").toGameSettings())
        assertEquals(GameSettings(), preferencesOf(intPreferencesKey("theme") to 1).toGameSettings())
    }

    @Test
    fun storedDelayAndSpeedOfTheRemovedSettingsAreIgnored() {
        val settings = preferencesOf(
            intPreferencesKey("das_ms") to 120,
            intPreferencesKey("arr_ms") to 30,
            sound to false,
        ).toGameSettings()
        assertEquals(GameSettings(sound = false), settings)
        val wrongType = preferencesOf(
            stringPreferencesKey("das_ms") to "120",
            stringPreferencesKey("arr_ms") to "30",
        )
        assertEquals(GameSettings(), wrongType.toGameSettings())
    }

    @Test
    fun hapticsFalseIsRead() {
        assertEquals(false, preferencesOf(haptics to false).toGameSettings().haptics)
    }

    @Test
    fun soundFalseIsRead() {
        assertEquals(false, preferencesOf(sound to false).toGameSettings().sound)
    }

    @Test
    fun musicFalseIsRead() {
        assertEquals(false, preferencesOf(music to false).toGameSettings().music)
    }

    @Test
    fun wrongTypedMusicFallsBackToTrue() {
        assertEquals(true, preferencesOf(intPreferencesKey("music") to 0).toGameSettings().music)
    }

    @Test
    fun ghostFalseIsRead() {
        assertEquals(false, preferencesOf(ghost to false).toGameSettings().ghost)
    }

    @Test
    fun stringUnderSoundGivesDefaultWhileOtherFieldsStillRead() {
        val settings = preferencesOf(
            stringPreferencesKey("sound") to "false",
            music to false,
        ).toGameSettings()
        assertEquals(GameSettings(music = false), settings)
    }

    @Test
    fun intUnderHapticsGivesDefaultWhileOtherFieldsStillRead() {
        val settings = preferencesOf(
            intPreferencesKey("haptics") to 0,
            ghost to false,
        ).toGameSettings()
        assertEquals(GameSettings(ghost = false), settings)
    }

    @Test
    fun wrongTypedValueUnderEveryKeyGivesAllDefaults() {
        val settings = preferencesOf(
            intPreferencesKey("haptics") to 0,
            intPreferencesKey("sound") to 0,
            intPreferencesKey("ghost") to 0,
            intPreferencesKey("music") to 0,
        ).toGameSettings()
        assertEquals(GameSettings(), settings)
    }

    @Test
    fun missingKeysGiveDefaultsWhilePresentKeysAreRead() {
        val settings = preferencesOf(music to false).toGameSettings()
        assertEquals(GameSettings(music = false), settings)
    }

    @Test
    fun eachSensitivityNameIsRead() {
        for (level in SwipeSensitivity.entries) {
            assertEquals(level, preferencesOf(sensitivity to level.name).toGameSettings().swipeSensitivity)
        }
    }

    @Test
    fun unknownSensitivityNameGivesNormalWhileOtherFieldsStillRead() {
        for (stored in listOf("MEDIUM", "high", "High", "0.75", "")) {
            val settings = preferencesOf(sensitivity to stored, sound to false).toGameSettings()
            assertEquals(GameSettings(sound = false), settings, "stored $stored")
        }
    }

    @Test
    fun wrongTypedSensitivityGivesNormalWhileOtherFieldsStillRead() {
        val number = preferencesOf(intPreferencesKey("swipe_sensitivity") to 2, sound to false)
        assertEquals(GameSettings(sound = false), number.toGameSettings())
        val flag = preferencesOf(booleanPreferencesKey("swipe_sensitivity") to true, ghost to false)
        assertEquals(GameSettings(ghost = false), flag.toGameSettings())
    }

    @Test
    fun everyLevelFromOneToTwentyIsRead() {
        for (level in 1..20) {
            assertEquals(level, preferencesOf(startLevel to level).toGameSettings().startLevel)
        }
    }

    @Test
    fun aStoredStartLevelThatIsNotALevelGivesOne() {
        for (stored in listOf(Int.MIN_VALUE, -1, 0, 21, Int.MAX_VALUE)) {
            val settings = preferencesOf(startLevel to stored, sound to false).toGameSettings()
            assertEquals(GameSettings(sound = false), settings, "stored $stored")
        }
        val wrongTypes = listOf(
            preferencesOf(stringPreferencesKey("start_level") to "5"),
            preferencesOf(longPreferencesKey("start_level") to 5L),
            preferencesOf(booleanPreferencesKey("start_level") to true),
        )
        for (stored in wrongTypes) assertEquals(GameSettings(), stored.toGameSettings())
    }
}
