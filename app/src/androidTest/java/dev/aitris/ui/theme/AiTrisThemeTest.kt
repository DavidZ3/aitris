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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.RecordingFeedback
import dev.aitris.awaitFullScreen
import dev.aitris.chooseMode
import dev.aitris.data.AppGraph
import dev.aitris.data.BestTimeStore
import dev.aitris.data.CheeseResult
import dev.aitris.data.HighScore
import dev.aitris.data.HighScoreStore
import dev.aitris.data.LifetimeStats
import dev.aitris.data.SettingsRepository
import dev.aitris.data.SprintResult
import dev.aitris.data.StatsStore
import dev.aitris.data.TimedResult
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import dev.aitris.game.GameScreen
import dev.aitris.game.GameViewModel
import dev.aitris.nav.AiTrisNavHost
import dev.aitris.ui.menu.ModePicker
import dev.aitris.ui.scores.ScoresScreen
import dev.aitris.ui.settings.SettingsScreen
import dev.aitris.ui.stats.StatsScreen
import kotlin.math.abs
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Longer than a screen transition, so that the screen is drawn opaque. */
private const val SETTLE_MS = 1_000L

/** For a color that the screen blends from two. */
private const val BLEND_TOLERANCE = 0.01f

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

    /** Nothing in it ever loads. */
    private object Loading : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { awaitCancellation() }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
            error("the test changes nothing")
    }

    private object NoScores : HighScoreStore {
        override val scores: Flow<List<HighScore>> = flowOf(emptyList())
        override suspend fun submit(score: HighScore) = error("the screen must not submit")
    }

    private class OneTime<T : TimedResult>(result: T) : BestTimeStore<T> {
        override val times: Flow<List<T>> = flowOf(listOf(result))
        override suspend fun submit(result: T) = error("the screen must not submit")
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
    fun theModePickerFollowsThePalette() {
        composeRule.setContent {
            AiTrisTheme(loud) { ModePicker(startLevel = 5, onStartLevel = {}, onMode = {}, onBack = {}, onSaveLevel = {}) }
        }

        assertShows(
            colorsShown(),
            "background" to loud.background,
            "the frame" to loud.wellBackground,
            "its border" to loud.wellBorder,
            "text" to loud.text,
            "\"Level\"" to loud.textMuted,
            "button" to loud.button,
            "buttonText" to loud.buttonText,
        )
    }

    /** Material draws a disabled button see-through, so its color is a blend with the frame behind it. */
    @Test
    fun theMinusAtLevelOneFollowsThePalette() {
        var disabled = Color.Unspecified
        composeRule.setContent {
            AiTrisTheme(loud) {
                disabled = ButtonDefaults.buttonColors().disabledContainerColor
                ModePicker(startLevel = 1, onStartLevel = {}, onMode = {}, onBack = {}, onSaveLevel = {})
            }
        }

        val minus = composeRule.onNodeWithContentDescription("Lower level").captureToImage().toPixelMap()
        val fill = minus[minus.width / 2, minus.height / 5]
        val expected = disabled.compositeOver(loud.wellBackground)

        assertEquals(loud.text, disabled.copy(alpha = 1f))
        assertTrue(
            "$fill instead of $expected",
            abs(fill.red - expected.red) <= BLEND_TOLERANCE &&
                abs(fill.green - expected.green) <= BLEND_TOLERANCE &&
                abs(fill.blue - expected.blue) <= BLEND_TOLERANCE,
        )
    }

    /** One table is empty and the others have a row. */
    @Test
    fun theScoresFollowThePaletteOnEveryTab() {
        composeRule.setContent {
            AiTrisTheme(loud) {
                ScoresScreen(
                    onBack = {},
                    store = NoScores,
                    sprintTimes = remember { OneTime(SprintResult(elapsedMs = 65_000, epochMillis = 0)) },
                    cheeseTimes = remember { OneTime(CheeseResult(elapsedMs = 65_000, pieces = 300, epochMillis = 0)) },
                )
            }
        }

        for (tab in listOf("Marathon", "Sprint", "Cheese")) {
            composeRule.onNodeWithText(tab).performClick()
            composeRule.waitForIdle()

            assertShows(
                colorsShown(),
                "background on $tab" to loud.background,
                "text on $tab" to loud.text,
                "textMuted on $tab" to loud.textMuted,
                "the chosen tab $tab" to loud.accent,
                "the line under the tabs on $tab" to loud.wellBorder,
                "button on $tab" to loud.button,
            )
        }
    }

    /** Between the picker and the game, while the settings load. */
    @Test
    fun theBackgroundWhileAGameLoadsFollowsThePalette() {
        composeRule.mainClock.autoAdvance = false
        val graph = AppGraph(Loading)
        composeRule.setContent { AiTrisTheme(loud) { AiTrisNavHost(graph = graph) } }
        composeRule.waitForIdle()

        composeRule.chooseMode()
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()

        assertEquals(setOf(loud.background), colorsShown())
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
