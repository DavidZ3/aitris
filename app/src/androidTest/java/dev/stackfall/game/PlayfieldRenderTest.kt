package dev.stackfall.game

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.stackfall.engine.ActivePiece
import dev.stackfall.engine.Board
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.PieceType
import dev.stackfall.engine.Rotation
import dev.stackfall.ui.theme.DuskPalette
import kotlin.math.abs
import kotlin.math.floor
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pixel tests of the base well: grid, border, locked blocks, highlight band and ghost outline.
 * They draw [PlayfieldCanvas] with [DuskPalette] and no flash, and compare screenshot pixels with
 * literals from APP.md sections 4 and 5. The expected colors are written out here on purpose and
 * are never read from [DuskPalette], so a wrong palette entry fails these tests.
 *
 * Board row `y` is drawn at screen row `19 - y`. Samples are taken at cell centres, or inside a
 * feature at least one pixel from its edges. Colour tolerance is 0.02 per channel. A one-pixel
 * grid line may be split over two pixels when its position is fractional, so grid lines are
 * measured as ink (the coverage summed over the pixels around the line) instead of one pixel.
 */
@RunWith(AndroidJUnit4::class)
class PlayfieldRenderTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snapshot = mutableStateOf(snapshotOf())
    private val showGhost = mutableStateOf(true)
    private val wellSize = mutableStateOf(WELL)

    @Before
    fun setUp() {
        composeRule.setContent { PlayfieldUnderTest() }
    }

    @Test
    fun emptyWellShowsBackgroundGridAndBorder() {
        val well = capture(snapshotOf())
        val cell = well.width / 10f

        assertNear(WELL_BACKGROUND, pixel(well, centre(well, col = 4, row = 10)), TOLERANCE, "empty cell")

        // One vertical grid line (between columns 4 and 5) and one horizontal (between rows 9 and 10).
        val vertical = inkAroundX(well, x = 5f * cell, y = centre(well, col = 0, row = 10).y)
        val horizontal = inkAroundY(well, y = 10f * cell, x = centre(well, col = 4, row = 0).x)
        assertInk(vertical, "vertical grid line")
        assertInk(horizontal, "horizontal grid line")

        assertNear(WELL_BORDER, pixel(well, borderSample(well)), TOLERANCE, "well border")
    }

    @Test
    fun lockedCellIsDrawnInItsColor() {
        val well = capture(snapshotOf(board = lockedO(x = 4, y = 4)))
        // The O at board (4, 4) covers screen row 15 in columns 4 and 5. Sample below the highlight.
        val cell = well.width / 10f
        val lower = Sample(x = 4.5f * cell, y = (15f + 0.75f) * cell)
        assertNear(PIECE_O, pixel(well, lower), TOLERANCE, "locked O, lower part of the cell")
    }

    @Test
    fun highlightBandUsesTheSpecAlpha() {
        val well = capture(snapshotOf(board = lockedO(x = 4, y = 4)))
        val cell = well.width / 10f
        // The band covers the top 35% of the body, which starts 6% into the cell. 20% of the cell
        // lies inside it, about 7 px from its top edge at the emulator density.
        val band = Sample(x = 4.5f * cell, y = (15f + 0.2f) * cell)
        assertNear(PIECE_O.mix(WHITE, HIGHLIGHT_ALPHA), pixel(well, band), TOLERANCE, "highlight band")
    }

    @Test
    fun ghostIsDrawnAsOutlineNotFill() {
        val well = capture(ghostSnapshot(), showGhost = true)
        val cell = well.width / 10f
        val centre = Sample(x = 4.5f * cell, y = 19.5f * cell)
        assertNear(WELL_BACKGROUND, pixel(well, centre), TOLERANCE, "ghost cell centre is not filled")

        // The outline is a stroke 8% of the cell wide, centred on the body edge 6% into the cell.
        // Sample the middle of that stroke on the left edge of ghost cell (4, 0).
        val outline = Sample(x = (4f + 0.06f) * cell, y = 19.5f * cell)
        assertNear(WELL_BACKGROUND.mix(PIECE_O, GHOST_ALPHA), pixel(well, outline), TOLERANCE, "ghost outline")
    }

    @Test
    fun borderIsDrawnAboveBlocks() {
        // At the 200 dp well the 1 dp visible border never reaches a block, whose inset is 6% of a
        // 20 dp cell. At 40 dp the inset is 0.24 dp, so the block reaches under the border, and a
        // border drawn first would be covered by the block.
        val well = capture(snapshotOf(board = lockedO(x = 0, y = 10)), size = SMALL_WELL)
        val cell = well.width / 10f
        // Pixel column 1 lies inside both the border band (0 to 1 dp) and the block body.
        val row = (9f + 0.5f) * cell
        assertNear(WELL_BORDER, pixel(well, Sample(1.5f, row)), TOLERANCE, "border over block")
    }

    @Test
    fun showGhostFalseHidesGhostPixels() {
        val shown = capture(ghostSnapshot(), showGhost = true)
        val cell = shown.width / 10f
        val outline = Sample(x = (4f + 0.06f) * cell, y = 19.5f * cell)
        assertNear(WELL_BACKGROUND.mix(PIECE_O, GHOST_ALPHA), pixel(shown, outline), TOLERANCE, "ghost shown")

        val hidden = capture(ghostSnapshot(), showGhost = false)
        assertNear(WELL_BACKGROUND, pixel(hidden, outline), TOLERANCE, "ghost hidden")
        // The active O at (4, 10) covers screen rows 8 and 9 and is still drawn.
        assertNear(PIECE_O, pixel(hidden, Sample(4.5f * cell, 9.5f * cell)), TOLERANCE, "active piece")
    }

    /** Sets the well's state, lets it redraw, and returns the screenshot of the well. */
    private fun capture(snapshot: GameSnapshot, showGhost: Boolean = true, size: DpSize = WELL): Bitmap {
        this.snapshot.value = snapshot
        this.showGhost.value = showGhost
        wellSize.value = size
        composeRule.waitForIdle()
        return composeRule.onNodeWithTag("playfield").captureToImage().asAndroidBitmap()
    }

    @Composable
    private fun PlayfieldUnderTest() {
        PlayfieldCanvas(
            snapshot = { snapshot.value },
            palette = DuskPalette,
            modifier = Modifier.size(wellSize.value),
            showGhost = showGhost.value,
            flash = { null },
            nanoTime = { 0L },
        )
    }

    private fun pixel(bitmap: Bitmap, sample: Sample): Rgb {
        val argb = bitmap.getPixel(floor(sample.x).toInt(), floor(sample.y).toInt())
        return Rgb(AndroidColor.red(argb) / 255f, AndroidColor.green(argb) / 255f, AndroidColor.blue(argb) / 255f)
    }

    /** The screen position of the centre of board column [col] and screen row [row]. */
    private fun centre(bitmap: Bitmap, col: Int, row: Int): Sample {
        val cell = bitmap.width / 10f
        return Sample((col + 0.5f) * cell, (row + 0.5f) * cell)
    }

    /** A pixel inside the visible border (0 to 1 dp from the edge), at the middle of the well height. */
    private fun borderSample(bitmap: Bitmap): Sample {
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        return Sample(floor(0.5f * density) + 0.5f, bitmap.height / 2f)
    }

    /** Ink of a vertical grid line at [x] (summed over the three pixel columns around it), on the row through [y]. */
    private fun inkAroundX(bitmap: Bitmap, x: Float, y: Float): Float {
        val left = floor(x).toInt()
        return (left - 1..left + 1).map { px -> coverage(pixel(bitmap, Sample(px + 0.5f, y))) }.sum()
    }

    /** Ink of a horizontal grid line at [y] (summed over the three pixel rows around it), in the column through [x]. */
    private fun inkAroundY(bitmap: Bitmap, y: Float, x: Float): Float {
        val top = floor(y).toInt()
        return (top - 1..top + 1).map { py -> coverage(pixel(bitmap, Sample(x, py + 0.5f))) }.sum()
    }

    /** How much of a grid-line colour [p] carries over the well background: 0 for background, 1 for gridLine. */
    private fun coverage(p: Rgb): Float {
        val dr = GRID_LINE.r - WELL_BACKGROUND.r
        val dg = GRID_LINE.g - WELL_BACKGROUND.g
        val db = GRID_LINE.b - WELL_BACKGROUND.b
        val qr = p.r - WELL_BACKGROUND.r
        val qg = p.g - WELL_BACKGROUND.g
        val qb = p.b - WELL_BACKGROUND.b
        return (qr * dr + qg * dg + qb * db) / (dr * dr + dg * dg + db * db)
    }

    private fun assertInk(ink: Float, what: String) {
        assertTrue("$what: expected about 1 pixel of ink, got $ink", abs(ink - 1f) <= INK_TOLERANCE)
    }

    private fun assertNear(expected: Rgb, actual: Rgb, tolerance: Float, what: String) {
        val diff = maxOf(abs(expected.r - actual.r), abs(expected.g - actual.g), abs(expected.b - actual.b))
        assertTrue("$what: expected $expected, got $actual (max channel difference $diff)", diff <= tolerance)
    }

    private fun lockedO(x: Int, y: Int): Board = Board.empty().lock(ActivePiece(PieceType.O, Rotation.SPAWN, x, y))

    /** An O at (4, 10) above a ghost O at (4, 0), so the ghost sits on the floor. */
    private fun ghostSnapshot(): GameSnapshot = snapshotOf(
        active = ActivePiece(PieceType.O, Rotation.SPAWN, 4, 10),
        ghost = ActivePiece(PieceType.O, Rotation.SPAWN, 4, 0),
    )

    private fun snapshotOf(
        board: Board = Board.empty(),
        active: ActivePiece? = null,
        ghost: ActivePiece? = null,
    ) = GameSnapshot(
        status = GameStatus.PLAYING,
        board = board,
        active = active,
        ghost = ghost,
        hold = null,
        holdAvailable = true,
        next = emptyList(),
        score = 0L,
        level = 1,
        lines = 0,
        combo = 0,
        backToBack = false,
        elapsedMs = 0L,
    )

    private data class Sample(val x: Float, val y: Float)

    private data class Rgb(val r: Float, val g: Float, val b: Float) {
        fun mix(to: Rgb, amount: Float) = Rgb(r + (to.r - r) * amount, g + (to.g - g) * amount, b + (to.b - b) * amount)
    }

    private companion object {
        /** Full well: 2:1 aspect (10 x 20 cells), so each cell is 20 dp. */
        val WELL = DpSize(200.dp, 400.dp)

        /** Small well, so the 1 dp border overlaps the block inset. See [borderIsDrawnAboveBlocks]. */
        val SMALL_WELL = DpSize(40.dp, 80.dp)

        /** APP.md section 5, Dusk palette, as literals. */
        val WELL_BACKGROUND = Rgb(0x1A / 255f, 0x1C / 255f, 0x2C / 255f)
        val GRID_LINE = Rgb(0x26 / 255f, 0x29 / 255f, 0x3D / 255f)
        val WELL_BORDER = Rgb(0x3A / 255f, 0x3F / 255f, 0x5C / 255f)

        /** APP.md section 5, classic O piece color. */
        val PIECE_O = Rgb(0xF0 / 255f, 0xF0 / 255f, 0x00 / 255f)
        val WHITE = Rgb(1f, 1f, 1f)

        /** APP.md section 4: the highlight is white at 0.18, the ghost outline is its colour at 0.5. */
        const val HIGHLIGHT_ALPHA = 0.18f
        const val GHOST_ALPHA = 0.5f

        /** Colour tolerance per channel, from the issue. */
        const val TOLERANCE = 0.02f

        /** Total ink of a one-pixel line is 1; splitting over neighbours keeps the sum near 1. */
        const val INK_TOLERANCE = 0.25f
    }
}
