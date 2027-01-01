package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Board
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.DuskPalette
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Where the parts of the game screen stand with the pieces beside the board, and how large they are.
 * Nothing here depends on what surrounds them or on how the numbers under the column are drawn.
 */
@RunWith(AndroidJUnit4::class)
class SideLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var viewModel by mutableStateOf(newViewModel(GameMode.MARATHON))
    private var place by mutableStateOf(NextPieces.RIGHT)
    private var size by mutableStateOf(OWNER)
    private var fontScale by mutableStateOf(1f)

    private fun show() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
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

    /** The node [tag] in dp from the top left corner of the screen. */
    private fun bounds(tag: String): Rect {
        val origin = composeRule.onNodeWithTag("screen").fetchSemanticsNode().positionInRoot
        val node = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val at = node.positionInRoot - origin
        return Rect(Offset(at.x, at.y) / DENSITY, Size(node.size.width / DENSITY, node.size.height / DENSITY))
    }

    private fun allBounds() = PARTS.associateWith(::bounds)

    @Test
    fun theDefaultIsTheColumnOnTheRightOfTheBoard() {
        assertEquals(NextPieces.RIGHT, GameSettings().nextPieces)
        show()

        val board = bounds(PLAYFIELD)
        for (tag in COLUMN) assertTrue("$tag is not right of the board", bounds(tag).left >= board.right)
        assertTrue(bounds(PAUSE).left >= board.right)
    }

    @Test
    fun onTheOwnersPhoneTheBoardAndColumnHaveTheDesignsSizes() {
        show()

        assertEquals(300f, bounds(PLAYFIELD).width, TOLERANCE)
        assertEquals(660f, bounds(PLAYFIELD).height, TOLERANCE)
        for (tag in listOf(HOLD, NEXT_COLUMN_TAG, SIDE_NUMBERS_TAG)) assertEquals(tag, 60f, bounds(tag).width, TOLERANCE)
        assertEquals(377f, bounds(HOLD).right, TOLERANCE)
        // The header band ends 104 dp down; board and column start 8 dp under it and end together.
        assertEquals(104f, bounds(TOP).bottom, TOLERANCE)
        assertEquals(112f, bounds(PLAYFIELD).top, TOLERANCE)
        assertEquals(111f, bounds(HOLD).top, TOLERANCE)
        assertEquals(bounds(PLAYFIELD).bottom + 1f, bounds(SIDE_NUMBERS_TAG).bottom, TOLERANCE)
    }

    @Test
    fun theTwoRowsAboveAreLeftOutWhereTheyDoNotFit() {
        show()
        size = DpSize(384.dp, 774.dp)
        advance()

        assertEquals(600f, bounds(PLAYFIELD).height, TOLERANCE)
        assertEquals(bounds(PLAYFIELD).bottom + 1f, bounds(SIDE_NUMBERS_TAG).bottom, TOLERANCE)
    }

    /** The label stands as far over its digits for the large number as for the small one. */
    @Test
    fun theHeadersLabelsStandEquallyFarOverTheirNumbers() {
        viewModel = GameViewModel(configFactory = { GameConfig(seed = 7L) }, loadBest = { 24_310L })
        show()
        for (side in listOf(NextPieces.RIGHT, NextPieces.LEFT)) {
            place = side
            advance()

            val score = inkRows(MAIN_NUMBER_TAG)
            val best = inkRows(BEST_TAG)

            assertEquals("$side score", 2, score.size)
            assertEquals("$side best", 2, best.size)
            val gap = { rows: List<IntRange> -> (rows[1].first - rows[0].last - 1) / DENSITY }
            assertEquals("$side gaps", gap(score), gap(best), 1f)
            assertEquals("$side gap", 9f, gap(score), 1.2f)
            // Both numbers stand on one line.
            val bottom = { tag: String, rows: List<IntRange> -> bounds(tag).top * DENSITY + rows[1].last }
            assertEquals("$side baseline", bottom(MAIN_NUMBER_TAG, score), bottom(BEST_TAG, best), DENSITY)
        }
    }

    /** The runs of pixel rows of the node [tag] that hold anything but its background, from the top. */
    private fun inkRows(tag: String): List<IntRange> {
        val image = composeRule.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().toPixelMap()
        val inked = (0 until image.height).filter { y ->
            (0 until image.width).any { x -> abs(image[x, y].luminance() - DuskPalette.band.luminance()) > INK }
        }
        val runs = mutableListOf<IntRange>()
        for (y in inked) {
            val last = runs.lastOrNull()
            if (last != null && last.last == y - 1) runs[runs.lastIndex] = last.first..y else runs += y..y
        }
        return runs
    }

    @Test
    fun holdIsOverNextAndTheNumbersAreUnderBoth() {
        show()

        assertTrue(bounds(HOLD).bottom < bounds(NEXT_COLUMN_TAG).top)
        assertTrue(bounds(NEXT_COLUMN_TAG).bottom < bounds(SIDE_NUMBERS_TAG).top)
    }

    @Test
    fun leftIsRightMirrored() {
        show()
        val right = allBounds()
        place = NextPieces.LEFT
        advance()
        val left = allBounds()

        for (tag in COLUMN + PLAYFIELD + PAUSE) {
            val a = right.getValue(tag)
            val b = left.getValue(tag)
            assertEquals(tag, OWNER.width.value - a.right, b.left, TOLERANCE)
            assertEquals(tag, a.top, b.top, TOLERANCE)
            assertEquals(tag, a.width, b.width, TOLERANCE)
        }
        val board = left.getValue(PLAYFIELD)
        for (tag in COLUMN) assertTrue("$tag is not left of the board", left.getValue(tag).right <= board.left)
    }

    @Test
    fun everythingFitsEveryScreenInEveryModeAndPlace() {
        show()
        for (screen in listOf(DpSize(320.dp, 640.dp), DpSize(320.dp, 800.dp), DpSize(360.dp, 740.dp), OWNER, DpSize(412.dp, 892.dp))) {
            for (side in listOf(NextPieces.LEFT, NextPieces.RIGHT)) {
                for (mode in GameMode.entries) {
                    size = screen
                    place = side
                    viewModel = newViewModel(mode)
                    advance()
                    val name = "$screen $side $mode"
                    val all = allBounds()
                    for ((tag, it) in all) {
                        assertTrue("$name: $tag $it", it.left >= 0f && it.right <= screen.width.value + TOLERANCE)
                        assertTrue("$name: $tag $it", it.top >= 0f && it.bottom <= screen.height.value + TOLERANCE)
                    }
                    val apart = COLUMN + PLAYFIELD + TOP
                    for (a in apart) {
                        for (b in apart) {
                            if (a != b) assertTrue("$name: $a over $b", !all.getValue(a).overlaps(all.getValue(b)))
                        }
                    }
                    val board = all.getValue(PLAYFIELD)
                    val inPixels = screen.width.value / 384f
                    assertTrue("$name: board $board", board.width <= 300f * inPixels + TOLERANCE)
                    assertTrue("$name: board $board", board.width >= 250f - TOLERANCE)
                    val rows = board.height / board.width * 10
                    assertTrue("$name: $rows rows", abs(rows - 20) < 0.1f || abs(rows - 22) < 0.1f)
                    val pause = all.getValue(PAUSE)
                    assertTrue("$name: pause $pause", pause.width >= 48f && pause.height >= 48f)
                }
            }
        }
    }

    @Test
    fun largeFontsMoveNothing() {
        show()
        val normal = allBounds()
        fontScale = 2f
        advance()

        assertEquals(normal, allBounds())
    }

    @Test
    fun theHeaderNamesTheScoreOrTheTimeAndTheNumbersTheRest() {
        show()
        for (label in listOf("HOLD", "NEXT", "SCORE", "LEVEL", "LINES")) {
            composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        }

        viewModel = newViewModel(GameMode.SPRINT)
        advance()

        val top = bounds(TOP)
        assertTrue(top.contains(bounds(HUD_TIME_TAG).center))
        for (label in listOf("TIME", "SCORE", "LEFT")) {
            composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        }
    }

    @Test
    fun theCountdownLiesOverTheSmallerBoard() {
        show()
        composeRule.onNodeWithTag(PAUSE).performClick()
        advance()
        composeRule.onNodeWithText("Resume").performClick()
        advance()

        val number = composeRule.onNodeWithText("3").fetchSemanticsNode().boundsInRoot.center
        val board = composeRule.onNodeWithTag(PLAYFIELD).fetchSemanticsNode().boundsInRoot
        assertEquals(board.center.x, number.x, DENSITY)
        assertEquals(board.center.y, number.y, DENSITY)
    }

    /** The column belongs to the gesture area: a swipe up on it holds, as one on the board does. */
    @Test
    fun aSwipeUpOnTheColumnHolds() {
        show()
        val column = bounds(NEXT_COLUMN_TAG)
        val area = bounds(GESTURE_AREA_TAG)
        assertTrue(area.contains(column.center))

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            val x = (column.center.x - area.left) * DENSITY
            val y = (column.center.y - area.top) * DENSITY
            down(Offset(x, y))
            repeat(8) { moveBy(Offset(0f, -40f), delayMillis = 16) }
            up()
        }
        advance()

        assertEquals(GameStatus.PLAYING, viewModel.state.value.status)
        assertTrue("nothing is held", viewModel.state.value.hold != null)
    }

    /** A saved stack that reaches into rows 20 and 21: the side layout draws it, above the line. */
    @Test
    fun aStackOverTheTopIsDrawnInTheTwoRowsAbove() {
        val game = Game(GameConfig(seed = 7L))
        game.start()
        val rows = List(22) { "J........." }.joinToString("\n")
        val saved = game.save().copy(boardText = Board.fromText(rows).toText(rows = Board.HEIGHT))
        viewModel = GameViewModel(initialGame = saved)
        show()
        // A continued game starts paused, and the pause overlay would dim the well.
        composeRule.runOnUiThread { viewModel.resume() }
        advance()

        val image = composeRule.onNodeWithTag(PLAYFIELD).captureToImage().toPixelMap()
        val cell = image.width / 10f
        for (row in 0 until 22) {
            val pixel = image[(cell * 0.5f).toInt(), (cell * (row + 0.6f)).toInt()]
            assertEquals("row $row from the top", DuskPalette.pieces.getValue(PieceType.J).blue, pixel.blue, 0.02f)
        }
    }

    @Test
    fun theScreenReaderHearsWhetherTheHeldPieceCanBeTaken() {
        show()
        assertEquals("Hold: empty", holdDescription())
        val first = viewModel.state.value.active!!.type

        play(Input.Hold)
        assertEquals("Hold: $first, not available", holdDescription())

        // The next lock makes hold available again.
        play(Input.HardDrop)
        assertEquals("Hold: $first", holdDescription())
    }

    private fun holdDescription(): String =
        composeRule.onNodeWithTag(HOLD).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    private fun play(input: Input) {
        composeRule.runOnUiThread { viewModel.onInput(input) }
        advance()
    }

    /** An upright I whose highest block is in row 21, the highest row of the taller well. */
    @Test
    fun anUprightPieceAtTheTopOfTheTallWellIsDrawn() {
        val game = Game(GameConfig(seed = 7L))
        game.start()
        val upright = ActivePiece(PieceType.I, Rotation.RIGHT, x = 3, y = 0)
        val lifted = upright.moved(0, 21 - upright.cells().maxOf { it.y })
        viewModel = GameViewModel(initialGame = game.save().copy(active = lifted))
        show()
        composeRule.runOnUiThread { viewModel.resume() }
        advance()
        // Gravity may have moved it down by now.
        val cells = viewModel.state.value.active!!.cells()

        assertEquals(PieceType.I, viewModel.state.value.active!!.type)
        assertTrue("not over the line: $cells", cells.count { it.y >= Board.VISIBLE_HEIGHT } >= 1)
        for (cell in cells) assertWell(cell.x, cell.y, PieceType.I)
    }

    /** A CHEESE stack below the line, which the junk that comes in after a lock lifts over it. */
    @Test
    fun cheeseJunkLiftsTheStackOverTheLine() {
        val game = Game(GameConfig(seed = 7L, mode = GameMode.CHEESE))
        game.start()
        // The 9 junk rows that come in lift a stack of 13 rows to row 21.
        val rows = List(Board.HEIGHT) { if (it >= Board.HEIGHT - 13) "J........." else ".........." }
        viewModel = GameViewModel(initialGame = game.save().copy(boardText = rows.joinToString("\n")))
        show()
        composeRule.runOnUiThread { viewModel.resume() }
        advance()
        assertEquals(0, junkRows())

        play(Input.HardDrop)

        assertEquals(9, junkRows())
        assertWell(0, 20, PieceType.J)
        assertWell(0, 21, PieceType.J)
    }

    @Test
    fun thePauseOverlayCoversTheTallerWell() {
        showTallStack()
        composeRule.onNodeWithTag(PAUSE).performClick()
        advance()

        assertEquals(GameStatus.PAUSED, viewModel.state.value.status)
        assertStackDimmed()
    }

    @Test
    fun theGameOverOverlayCoversTheTallerWell() {
        showTallStack()
        var drops = 0
        while (viewModel.state.value.status != GameStatus.GAME_OVER) {
            assertTrue("no game over after $drops drops", drops++ < 100)
            play(Input.HardDrop)
        }
        var frames = 0
        while (composeRule.onAllNodesWithTag("gameOverOverlay").fetchSemanticsNodes().isEmpty()) {
            assertTrue("no game over screen after $frames frames", frames++ < 120)
            composeRule.mainClock.advanceTimeByFrame()
        }

        assertStackDimmed()
    }

    /** The rows with one hole, which only the junk rows are here. */
    private fun junkRows() =
        viewModel.state.value.board.toText(rows = Board.HEIGHT).lines().count { line -> line.count { it != '.' } == 9 }

    /** A running Marathon game with column 0 filled in all 22 rows of the taller well. */
    private fun showTallStack() {
        val game = Game(GameConfig(seed = 7L))
        game.start()
        val rows = List(22) { "J........." }.joinToString("\n")
        val saved = game.save().copy(boardText = Board.fromText(rows).toText(rows = Board.HEIGHT))
        viewModel = GameViewModel(initialGame = saved)
        show()
        composeRule.runOnUiThread { viewModel.resume() }
        advance()
        for (row in 0 until 22) assertWell(0, row, PieceType.J)
    }

    /** What the screen shows in the middle of the cell, [row] counted from the floor of a 22-row well. */
    private fun wellPixel(column: Int, row: Int): Color {
        val image = composeRule.onNodeWithTag(PLAYFIELD).captureToImage().toPixelMap()
        val cell = image.width / 10f
        assertEquals("rows of the well", 22f, image.height / cell, 0.1f)
        return image[(cell * (column + 0.5f)).toInt(), (cell * (21 - row + 0.6f)).toInt()]
    }

    private fun assertWell(column: Int, row: Int, type: PieceType) {
        val expected = DuskPalette.pieces.getValue(type)
        val pixel = wellPixel(column, row)
        val message = "column $column row $row: $pixel"
        assertEquals(message, expected.red, pixel.red, 0.02f)
        assertEquals(message, expected.green, pixel.green, 0.02f)
        assertEquals(message, expected.blue, pixel.blue, 0.02f)
    }

    /** The two rows above the line and the floor row, each under the 0.85 of the overlay. */
    private fun assertStackDimmed() {
        val full = DuskPalette.pieces.getValue(PieceType.J).blue
        val dimmed = DuskPalette.background.blue * 0.85f + full * 0.15f
        for (row in listOf(0, 20, 21)) {
            assertEquals("row $row", dimmed, wellPixel(0, row).blue, 0.03f)
        }
    }

    private fun newViewModel(mode: GameMode) = GameViewModel(configFactory = { GameConfig(seed = 7L, mode = mode) })

    private companion object {
        const val DENSITY = 2.5f
        const val SETTLE_MS = 500L
        const val TOLERANCE = 0.8f
        val OWNER = DpSize(384.dp, 832.dp)
        const val TOP = "topBar"
        const val PAUSE = "pauseButton"
        const val HOLD = "holdPreview"
        const val PLAYFIELD = "playfield"
        const val INK = 0.03f
        val COLUMN = listOf(HOLD, NEXT_COLUMN_TAG, SIDE_NUMBERS_TAG)
        val PARTS = COLUMN + listOf(TOP, PAUSE, PLAYFIELD)
    }
}
