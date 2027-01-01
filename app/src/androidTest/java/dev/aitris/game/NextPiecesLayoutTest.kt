package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.PLAYFIELD_TAG
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.DuskPalette
import kotlin.math.abs
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The game screen with the next pieces beside the board and in the top bar, in a box that stands
 * for the screen of a phone. See APP.md section 6.
 */
@RunWith(AndroidJUnit4::class)
class NextPiecesLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var place by mutableStateOf(NextPieces.RIGHT)
    private var width by mutableStateOf(384.dp)
    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = SEED) })
    private var density = 0f

    @Before
    fun manualClock() {
        composeRule.mainClock.autoAdvance = false
    }

    private fun show(at: NextPieces, boxWidth: Dp = 384.dp) {
        place = at
        width = boxWidth
        composeRule.setContent {
            Box(
                Modifier
                    .requiredSize(width, HEIGHT)
                    .consumeWindowInsets(WindowInsets.safeDrawing)
                    .testTag(SCREEN_TAG),
            ) {
                GameScreen(onQuit = {}, viewModel = viewModel, settings = GameSettings(nextPieces = place))
            }
        }
        advance()
        density = composeRule.density.density
    }

    private fun advance() {
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    private fun change(action: () -> Unit) {
        composeRule.runOnUiThread(action)
        advance()
    }

    private fun state(): GameSnapshot = composeRule.runOnUiThread { viewModel.state.value }

    /** Where the node is laid out in dp from the top left of the screen box, not clipped. */
    private fun rect(tag: String): Rect {
        val screen = composeRule.onNodeWithTag(SCREEN_TAG).fetchSemanticsNode().positionInRoot
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        val inRoot = node.size.toSize().toRect().translate(node.positionInRoot - screen)
        return Rect(inRoot.left / density, inRoot.top / density, inRoot.right / density, inRoot.bottom / density)
    }

    private fun count(tag: String): Int = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun rightTheColumnStandsBesideTheWellAndStartsAtItsTop() {
        show(NextPieces.RIGHT)

        val well = rect(PLAYFIELD_TAG)
        val column = rect(NEXT_COLUMN_TAG)
        assertEquals("the well's width", 320f, well.width, 1f)
        assertEquals("1:2", 640f, well.height, 1f)
        assertEquals("the well's left edge", 8f, well.left, 1f)
        assertEquals("column width", 48f, column.width, 1f)
        assertEquals("gap", 4f, column.left - well.right, 1f)
        assertEquals("4 dp from the edge of the screen", 380f, column.right, 1f)
        assertEquals("level with the top", well.top, column.top, 1f)
        val area = rect(GESTURE_AREA_TAG)
        assertEquals("the well is centered down", area.center.y, well.center.y, 1f)
    }

    @Test
    fun leftIsTheMirrorOfRight() {
        show(NextPieces.RIGHT)
        val well = rect(PLAYFIELD_TAG)
        val column = rect(NEXT_COLUMN_TAG)

        change { place = NextPieces.LEFT }

        assertMirrored(well, rect(PLAYFIELD_TAG))
        assertMirrored(column, rect(NEXT_COLUMN_TAG))
    }

    private fun assertMirrored(right: Rect, left: Rect) {
        assertEquals("left edge", 384f - right.right, left.left, 1f)
        assertEquals("right edge", 384f - right.left, left.right, 1f)
        assertEquals("top", right.top, left.top, 1f)
        assertEquals("bottom", right.bottom, left.bottom, 1f)
    }

    @Test
    fun topKeepsTheWellLargeAndThreePiecesInTheBar() {
        show(NextPieces.TOP)

        assertEquals(0, count(NEXT_COLUMN_TAG))
        assertEquals(listOf(1, 1, 1, 0), (0..3).map { count("next$it") })
        val well = rect(PLAYFIELD_TAG)
        assertEquals("as high as the screen allows", 690f, well.height, 1f)
        assertEquals("centered", 192f, well.center.x, 1f)
    }

    @Test
    fun besideTheBoardTheBarHasNoNextPieces() {
        for (at in listOf(NextPieces.LEFT, NextPieces.RIGHT)) {
            if (at == NextPieces.LEFT) show(at) else change { place = at }

            assertEquals(listOf(0, 0, 0), (0..2).map { count("next$it") })
            assertTrue("NEXT is still written", !hasNode { "NEXT" in texts(it) })
            assertEquals(1, count("holdPreview"))
            assertEquals(1, count("pauseButton"))
        }
    }

    @Test
    fun columnAndWellFitNarrowAndWideScreens() {
        show(NextPieces.RIGHT)
        for (boxWidth in listOf(320.dp, 360.dp, 412.dp)) {
            for (at in listOf(NextPieces.LEFT, NextPieces.RIGHT)) {
                change {
                    width = boxWidth
                    place = at
                }
                val well = rect(PLAYFIELD_TAG)
                val column = rect(NEXT_COLUMN_TAG)
                val message = "$at at $boxWidth: well $well, column $column"
                assertTrue(message, well.left >= 0f && column.left >= 0f)
                assertTrue(message, well.right <= boxWidth.value + 0.5f && column.right <= boxWidth.value + 0.5f)
                assertTrue(message, !well.overlaps(column))
                assertEquals(message, 48f, column.width, 1f)
                assertTrue("the five pieces need 228 dp: $message", column.height >= 228f)
                // All the width the column leaves, unless the height of the screen is the limit.
                val widest = min(boxWidth.value - 16f - 48f, 345f)
                assertEquals(message, widest, well.width, 1f)
            }
        }
    }

    @Test
    fun theColumnShowsTheNextFivePiecesFromTheTop() {
        show(NextPieces.RIGHT)
        assertColumnShows(state().next.take(5))
        val before = state().next.take(5)

        change { viewModel.onInput(Input.HardDrop) }

        assertNotEquals(before, state().next.take(5))
        assertColumnShows(state().next.take(5))
    }

    /** Each part of the column holds the color of its piece and of no other. */
    private fun assertColumnShows(expected: List<PieceType>) {
        val image = composeRule.onNodeWithTag(NEXT_COLUMN_TAG).captureToImage().toPixelMap()
        val found = PARTS.map { (top, bottom) ->
            val colors = mutableSetOf<PieceType>()
            for (y in (top * density).toInt() until (bottom * density).toInt()) {
                for (x in 0 until image.width) {
                    val pixel = image[x, y]
                    PieceType.entries.firstOrNull { near(pixel, DuskPalette.pieces.getValue(it)) }?.let(colors::add)
                }
            }
            colors
        }
        assertEquals(expected.map { setOf(it) }, found)
    }

    private fun near(a: Color, b: Color): Boolean =
        abs(a.red - b.red) < 0.02f && abs(a.green - b.green) < 0.02f && abs(a.blue - b.blue) < 0.02f

    @Test
    fun aScreenReaderHearsTheNextPiecesOnce() {
        show(NextPieces.LEFT)

        val expected = "Next pieces: " + state().next.take(5).joinToString { it.name }
        val description = composeRule.onNodeWithTag(NEXT_COLUMN_TAG).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.ContentDescription)
        assertEquals(listOf(expected), description)
        val naming = composeRule.onAllNodes(
            SemanticsMatcher("names the next pieces") { node ->
                texts(node.config.getOrNull(SemanticsProperties.Text), node.config.getOrNull(SemanticsProperties.ContentDescription))
                    .any { it.contains("next", ignoreCase = true) }
            },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertEquals(1, naming.size)
    }

    private fun texts(text: List<Any>?, description: List<String>?): List<String> =
        text.orEmpty().map { it.toString() } + description.orEmpty()

    private fun texts(node: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        texts(node.config.getOrNull(SemanticsProperties.Text), node.config.getOrNull(SemanticsProperties.ContentDescription))

    private fun hasNode(matches: (androidx.compose.ui.semantics.SemanticsNode) -> Boolean): Boolean =
        composeRule.onAllNodes(SemanticsMatcher("matches", matches), useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theCountdownIsCenteredOnTheWellBesideTheColumn() {
        show(NextPieces.LEFT)
        for (at in listOf(NextPieces.LEFT, NextPieces.RIGHT)) {
            change {
                place = at
                viewModel.pause()
            }
            composeRule.onNodeWithText("Resume").performClick()
            advance()

            val countdown = rect("countdown")
            val well = rect(PLAYFIELD_TAG)
            assertEquals("$at across", well.center.x, countdown.center.x, 1f)
            assertEquals("$at down", well.center.y, countdown.center.y, 1f)

            // Let it end, so that the next round has a game to pause.
            composeRule.mainClock.advanceTimeBy(COUNTDOWN_MS)
        }
    }

    /** The left third is a third of the screen, whatever stands beside the board. */
    @Test
    fun tapsAndSwipesWorkOnTheColumnAsOnTheWell() {
        show(NextPieces.LEFT)

        tapAt { Offset(rect(NEXT_COLUMN_TAG).center.x, rect(NEXT_COLUMN_TAG).center.y) }
        assertEquals("a tap on the column at the left", Rotation.LEFT, checkNotNull(state().active).rotation)

        change { place = NextPieces.RIGHT }
        tapAt { Offset(rect(NEXT_COLUMN_TAG).center.x, rect(NEXT_COLUMN_TAG).center.y) }
        assertEquals("a tap on the column at the right", Rotation.SPAWN, checkNotNull(state().active).rotation)

        val x = checkNotNull(state().active).x
        val from = rect(NEXT_COLUMN_TAG).center
        val cell = rect(PLAYFIELD_TAG).width / 10f
        touch(from) { start ->
            down(start)
            moveTo(start - Offset(cell * density, 0f), delayMillis = 100)
            up()
        }
        assertEquals("a swipe that starts on the column", x - 1, checkNotNull(state().active).x)
    }

    private fun tapAt(at: () -> Offset) = touch(at()) { position ->
        down(position)
        up()
    }

    /** Touches the gesture area at [at], given in dp on the screen box. */
    private fun touch(at: Offset, gesture: androidx.compose.ui.test.TouchInjectionScope.(Offset) -> Unit) {
        val area = rect(GESTURE_AREA_TAG)
        val position = Offset((at.x - area.left) * density, (at.y - area.top) * density)
        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput { gesture(position) }
        advance()
    }

    private companion object {
        const val SCREEN_TAG = "screen"
        const val SETTLE_MS = 300L
        const val COUNTDOWN_MS = 2_000L
        val HEIGHT = 774.dp

        /** The parts of the column from its top, in dp. */
        val PARTS = listOf(0f to 56f, 56f to 98f, 98f to 140f, 140f to 182f, 182f to 224f)

        /** A game whose first piece is not an O, which does not turn. */
        val SEED = (1L..50L).first { seed ->
            Game(GameConfig(seed = seed)).apply { start() }.snapshot().active?.type != PieceType.O
        }
    }
}
