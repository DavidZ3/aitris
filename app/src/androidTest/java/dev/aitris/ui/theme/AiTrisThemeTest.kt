package dev.aitris.ui.theme

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.RecordingFeedback
import dev.aitris.awaitFullScreen
import dev.aitris.data.LifetimeStats
import dev.aitris.data.SettingsRepository
import dev.aitris.data.StatsStore
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import dev.aitris.game.GameScreen
import dev.aitris.game.GameViewModel
import dev.aitris.nav.AiTrisNavHost
import dev.aitris.ui.settings.SettingsScreen
import dev.aitris.ui.stats.StatsScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The palette given to [AiTrisTheme] reaches the screens and the Material buttons. [loud] shares no
 * color with Dusk, so a color that does not follow the theme is found among the pixels.
 */
@RunWith(AndroidJUnit4::class)
class AiTrisThemeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val loud = Palette(
        background = Color(0xFF003300),
        wellBackground = Color(0xFF330033),
        gridLine = Color(0xFF444400),
        wellBorder = Color(0xFF004444),
        text = Color(0xFFFFFF01),
        textMuted = Color(0xFF01FFFF),
        accent = Color(0xFFFF01FF),
        button = Color(0xFFFF8001),
        buttonText = Color(0xFF000080),
        pieces = DuskPalette.pieces,
        junk = Color(0xFFC0C0C0),
    )

    private val colorsOfDusk = with(DuskPalette) {
        setOf(background, wellBackground, gridLine, wellBorder, text, textMuted, accent, button, buttonText)
    }

    private object EmptyStats : StatsStore {
        override val stats: Flow<LifetimeStats> = flowOf(LifetimeStats())
        override suspend fun record(mode: GameMode, final: GameSnapshot) = error("the screen must not record")
    }

    /** One switch is off, the others are on. */
    private object SoundOff : DataStore<Preferences> {
        override val data: Flow<Preferences> = flowOf(preferencesOf(booleanPreferencesKey("sound") to false))
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
            error("the test changes nothing")
    }

    /** Every color on the screen. */
    private fun colorsShown(): Set<Color> {
        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        return buildSet {
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) add(pixels[x, y])
        }
    }

    private fun assertShows(shown: Set<Color>, vararg expected: Pair<String, Color>) {
        for ((name, color) in expected) assertTrue("$name is not shown", color in shown)
        assertEquals("colors of Dusk", emptySet<Color>(), shown intersect colorsOfDusk)
    }

    @Composable
    private fun Statistics() = StatsScreen(onBack = {}, store = EmptyStats)

    @Composable
    private fun Settings() {
        val repository = remember { SettingsRepository(SoundOff) }
        SettingsScreen(onBack = {}, repository = repository)
    }

    @Composable
    private fun Game(game: GameViewModel) =
        GameScreen(onQuit = {}, viewModel = game, createFeedback = { RecordingFeedback() })

    private fun assertSettingsShowLoud() = assertShows(
        colorsShown(),
        "background" to loud.background,
        "text" to loud.text,
        "a switch that is on" to loud.accent,
        "a switch that is off" to loud.wellBackground,
        "its thumb" to loud.textMuted,
        "button" to loud.button,
    )

    /** Not the grid: its thin lines are blended with the well, so no pixel has their exact color. */
    private fun assertGameShowsLoud() = assertShows(
        colorsShown(),
        "background" to loud.background,
        "wellBackground" to loud.wellBackground,
        "wellBorder" to loud.wellBorder,
        "text" to loud.text,
    )

    /** "Back" is a text button, so its label has the color of the buttons. */
    @Test
    fun theStatisticsFollowThePalette() {
        composeRule.setContent { AiTrisTheme(loud) { Statistics() } }

        assertShows(
            colorsShown(),
            "background" to loud.background,
            "text" to loud.text,
            "textMuted" to loud.textMuted,
            "button" to loud.button,
        )
    }

    /** Through the nav host, which the app starts with. */
    @Test
    fun theMenuFollowsThePalette() {
        composeRule.setContent { AiTrisTheme(loud) { AiTrisNavHost() } }

        assertShows(
            colorsShown(),
            "background" to loud.background,
            "the title" to loud.accent,
            "button" to loud.button,
            "buttonText" to loud.buttonText,
        )
    }

    @Test
    fun theSettingsFollowThePalette() {
        composeRule.setContent { AiTrisTheme(loud) { Settings() } }

        assertSettingsShowLoud()
    }

    @Test
    fun theGameScreenFollowsThePalette() {
        composeRule.mainClock.autoAdvance = false
        val game = GameViewModel()
        composeRule.setContent { AiTrisTheme(loud) { Game(game) } }
        composeRule.awaitFullScreen(composeRule.activity)

        assertGameShowsLoud()
    }

    /** Material draws a disabled button in other colors, mostly see-through. */
    @Test
    fun aDisabledButtonFollowsThePaletteToo() {
        lateinit var filled: ButtonColors
        lateinit var text: ButtonColors
        composeRule.setContent {
            AiTrisTheme(loud) {
                filled = ButtonDefaults.buttonColors()
                text = ButtonDefaults.textButtonColors()
            }
        }
        composeRule.waitForIdle()

        assertEquals(loud.text, filled.disabledContainerColor.copy(alpha = 1f))
        assertEquals(loud.textMuted, filled.disabledContentColor.copy(alpha = 1f))
        assertEquals(loud.textMuted, text.disabledContentColor.copy(alpha = 1f))
    }

    /** As when the player picks another theme in Settings. */
    @Test
    fun aNewPaletteArrivesWhileTheScreenIsShown() {
        var palette by mutableStateOf(DuskPalette)
        composeRule.setContent {
            AiTrisTheme(palette) {
                Column(Modifier.background(LocalPalette.current.background)) {
                    Button(onClick = {}) { Text("Play") }
                    Statistics()
                }
            }
        }
        composeRule.onNodeWithText("Play").assertExists()
        assertTrue("Dusk is not shown first", DuskPalette.button in colorsShown())

        composeRule.runOnUiThread { palette = loud }

        assertShows(
            colorsShown(),
            "background" to loud.background,
            "text" to loud.text,
            "button" to loud.button,
            "buttonText" to loud.buttonText,
        )
    }

    /** The screen where a player will pick a theme. */
    @Test
    fun aNewPaletteArrivesWhileTheSettingsAreShown() {
        var palette by mutableStateOf(DuskPalette)
        composeRule.setContent { AiTrisTheme(palette) { Settings() } }
        assertTrue("Dusk is not shown first", DuskPalette.accent in colorsShown())

        composeRule.runOnUiThread { palette = loud }

        assertSettingsShowLoud()
    }

    @Test
    fun aNewPaletteArrivesWhileAGameIsShown() {
        composeRule.mainClock.autoAdvance = false
        val game = GameViewModel()
        var palette by mutableStateOf(DuskPalette)
        composeRule.setContent { AiTrisTheme(palette) { Game(game) } }
        composeRule.awaitFullScreen(composeRule.activity)
        assertTrue("Dusk is not shown first", DuskPalette.wellBackground in colorsShown())

        composeRule.runOnUiThread { palette = loud }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }

        assertGameShowsLoud()
    }
}
