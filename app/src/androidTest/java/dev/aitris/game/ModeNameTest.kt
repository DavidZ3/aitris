package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Board
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.DuskPalette
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The name of the mode on the top two rows of the well (APP.md section 6). */
@OptIn(InternalComposeTracingApi::class)
@RunWith(AndroidJUnit4::class)
class ModeNameTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var viewModel by mutableStateOf(newViewModel(GameMode.MARATHON))
    private var place by mutableStateOf(NextPieces.RIGHT)
    private var size by mutableStateOf(OWNER)
    private var fontScale by mutableStateOf(1f)
    private val runs = RunCounter()

    /** The widths of the four words as the spec sets them, at a text size of [REFERENCE_PX]. */
    private val referenceWidths = mutableMapOf<GameMode, Int>()

    @After
    fun stopCounting() {
        Composer.setTracer(NoTracer)
    }

    private fun show() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val measurer = rememberTextMeasurer()
            val plain = Density(LocalDensity.current.density, 1f)
            for ((mode, word) in WORDS) {
                val text = REFERENCE_PX / plain.density
                val style = TextStyle(fontSize = text.sp, fontWeight = FontWeight.Bold, letterSpacing = (text * 0.23f).sp)
                // Android adds the letter spacing half before and half after each letter.
                referenceWidths[mode] = measurer.measure(word, style, density = plain).size.width
            }
            CompositionLocalProvider(LocalDensity provides Density(DENSITY, fontScale)) {
                Box(
                    Modifier
                        .requiredSize(size.width, size.height)
                        .consumeWindowInsets(WindowInsets.safeDrawing)
                        .testTag("screen"),
                ) {
                    GameScreen(onQuit = {}, viewModel = viewModel, settings = GameSettings(nextPieces = place))
                }
            }
        }
        advance()
    }

    private fun advance() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    private fun well(): PixelMap = composeRule.onNodeWithTag(PLAYFIELD).captureToImage().toPixelMap()

    /** The box around every pixel of the well that has a color of the name, in pixels. */
    private class Ink(val left: Int, val top: Int, val right: Int, val bottom: Int, val count: Int) {
        override fun toString() = "$left,$top to $right,$bottom ($count)"
    }

    private fun ink(image: PixelMap): Ink? {
        val colors = nameColors()
        var left = image.width
        var top = image.height
        var right = -1
        var bottom = -1
        var count = 0
        // The name lies in the top two rows; the edges of the line under them blend into its color.
        for (y in EDGE until (image.width / 10f * 2).toInt() - EDGE) {
            for (x in EDGE until image.width - EDGE) {
                if (colors.none { near(it, image[x, y]) }) continue
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x)
                bottom = maxOf(bottom, y)
                count++
            }
        }
        return if (count == 0) null else Ink(left, top, right + 1, bottom + 1, count)
    }

    private fun nameColors() = listOf(DuskPalette.wellBackground, DuskPalette.bufferBackground)
        .map { DuskPalette.modeName.compositeOver(it) }

    private fun near(a: Color, b: Color) =
        abs(a.red - b.red) < COLOR && abs(a.green - b.green) < COLOR && abs(a.blue - b.blue) < COLOR

    /** The name of [mode] stands in the middle of the top two rows, as large as the cell asks. */
    private fun assertName(mode: GameMode, message: String) {
        val image = well()
        val cell = image.width / 10f
        val ink = checkNotNull(ink(image)) { "$message: no name" }
        val about = "$message: $ink in cells of $cell"
        assertEquals("$about, center x", image.width / 2f, (ink.left + ink.right) / 2f, cell * 0.08f)
        assertEquals("$about, center y", cell, (ink.top + ink.bottom) / 2f, cell * 0.08f)
        assertEquals("$about, height", cell * 0.84f * 0.711f, (ink.bottom - ink.top).toFloat(), cell * 0.08f)
        // The box of the word has half a space of room at each end, and the letters a little of their own.
        val size = cell * 0.84f
        val word = referenceWidths.getValue(mode) * size / REFERENCE_PX - size * 0.23f
        assertEquals("$about, width of ${WORDS.getValue(mode)}", word, (ink.right - ink.left).toFloat(), cell * 0.14f)
    }

    @Test
    fun eachModeShowsItsOwnNameInEveryPlaceAndWidth() {
        show()
        for (screen in listOf(DpSize(320.dp, 640.dp), OWNER, DpSize(412.dp, 892.dp))) {
            for (side in NextPieces.entries) {
                for (mode in GameMode.entries) {
                    size = screen
                    place = side
                    viewModel = newViewModel(mode)
                    advance()
                    assertName(mode, "$screen $side $mode")
                }
            }
        }
    }

    @Test
    fun itStandsOnTheTopTwoRowsAlsoWhereTheWellHasTwenty() {
        show()
        assertEquals(22f, well().let { it.height / (it.width / 10f) }, 0.1f)

        size = DpSize(384.dp, 774.dp)
        advance()

        assertEquals(20f, well().let { it.height / (it.width / 10f) }, 0.1f)
        assertName(GameMode.MARATHON, "20 rows")
    }

    @Test
    fun aLargeSystemFontChangesNothing() {
        show()
        val normal = checkNotNull(ink(well())).toString()

        fontScale = 2f
        advance()

        assertEquals(normal, checkNotNull(ink(well())).toString())
    }

    @Test
    fun aStackOnTheTopRowsCoversIt() {
        val game = Game(GameConfig(seed = 7L))
        game.start()
        // Column 9 stays empty, so that no row is full; the name does not reach it.
        val rows = List(22) { "JJJJJJJJJ." }.joinToString("\n")
        val upright = ActivePiece(PieceType.I, Rotation.RIGHT, x = 7, y = 0)
        val lastColumn = upright.moved(9 - upright.cells().first().x, -upright.cells().minOf { it.y })
        val board = Board.fromText(rows).toText(Board.HEIGHT)
        viewModel = GameViewModel(initialGame = game.save().copy(boardText = board, active = lastColumn))
        show()
        composeRule.runOnUiThread { viewModel.resume() }
        advance()

        // Blocks leave a thin gap to their cell; inside it nothing of the name is left.
        val image = well()
        val cell = image.width / 10f
        var covered = 0
        for (row in 0 until 2) {
            for (column in 0 until 9) {
                for (y in inside(row, cell)) {
                    for (x in inside(column, cell)) {
                        assertTrue("name at $x,$y", nameColors().none { near(it, image[x, y]) })
                        covered++
                    }
                }
            }
        }
        assertTrue(covered > 0)
    }

    private fun inside(index: Int, cell: Float) = (cell * (index + 0.2f)).toInt()..(cell * (index + 0.8f)).toInt()

    @Test
    fun aContinuedGameShowsItsOwnModeAndAScreenReaderHearsItOnce() {
        val game = Game(GameConfig(seed = 7L, mode = GameMode.SPRINT))
        game.start()
        viewModel = GameViewModel(initialGame = game.save())
        show()
        composeRule.runOnUiThread { viewModel.resume() }
        advance()

        assertName(GameMode.SPRINT, "continued")
        val nodes = allNodes(composeRule.onNodeWithTag("screen", useUnmergedTree = true).fetchSemanticsNode())
        assertEquals(listOf("Sprint"), nodes.mapNotNull { it.config.getOrNull(SemanticsProperties.PaneTitle) })
        val spoken = nodes.flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        assertTrue("$spoken", spoken.none { it.contains("sprint", ignoreCase = true) })
    }

    private fun allNodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::allNodes)

    @Test
    fun aFallingPieceAndARunningTimeDoNotComposeIt() {
        Composer.setTracer(runs)
        viewModel = newViewModel(GameMode.SPRINT)
        show()
        composeRule.runOnUiThread { viewModel.restart() }
        advance()
        assertTrue("never counted", runs.of(GROUND) > 0)
        val before = viewModel.state.value
        runs.clear()

        repeat(FRAMES) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }

        assertTrue("the time stands", viewModel.state.value.elapsedMs > before.elapsedMs)
        assertTrue("the piece did not fall", viewModel.state.value.active != before.active)
        assertEquals(0, runs.of(GROUND))
    }

    /** The well alone: blocks that move are drawn, and the ground with the name is neither laid out nor drawn. */
    @Test
    fun movingPiecesDoNotLayOutOrDrawTheName() {
        val game = Game(GameConfig(seed = 7L))
        game.start()
        var snapshot by mutableStateOf<GameSnapshot>(game.snapshot())
        var mode by mutableStateOf(GameMode.MARATHON)
        var layouts = 0
        var draws = 0
        composeRule.setContent {
            Playfield(
                snapshot = { snapshot },
                palette = DuskPalette,
                modifier = Modifier.requiredSize(200.dp, 400.dp),
                flash = { null },
                flashAgeMs = { 0f },
                mode = mode,
                onNameLayout = { layouts++ },
                onGroundDraw = { draws++ },
            )
        }
        composeRule.waitForIdle()
        assertEquals(1, layouts)
        val drawn = draws
        assertTrue(drawn > 0)
        val empty = well()[100, 100]

        repeat(5) {
            game.tick(1_000L)
            snapshot = game.snapshot()
            composeRule.waitForIdle()
        }

        val active = checkNotNull(snapshot.active)
        assertTrue("the piece did not fall", active.y < 19)
        val image = well()
        val cell = image.width / 10
        val block = active.cells().first()
        assertTrue("the piece is not drawn", image[block.x * cell + cell / 2, (19 - block.y) * cell + cell / 2] != empty)
        assertEquals(1, layouts)
        assertEquals(drawn, draws)

        mode = GameMode.ZEN
        composeRule.waitForIdle()
        assertEquals(2, layouts)
    }

    private fun newViewModel(mode: GameMode) = GameViewModel(configFactory = { GameConfig(seed = 7L, mode = mode) })

    private companion object {
        const val DENSITY = 2.5f
        const val SETTLE_MS = 500L
        const val FRAMES = 90
        const val REFERENCE_PX = 100f
        const val COLOR = 1.2f / 255
        const val EDGE = 6
        const val PLAYFIELD = "playfield"
        const val GROUND = "dev.aitris.game.WellGround"
        val OWNER = DpSize(384.dp, 832.dp)
        val WORDS = mapOf(
            GameMode.MARATHON to "MARATHON",
            GameMode.SPRINT to "SPRINT",
            GameMode.CHEESE to "CHEESE",
            GameMode.ZEN to "ZEN",
        )
    }
}
