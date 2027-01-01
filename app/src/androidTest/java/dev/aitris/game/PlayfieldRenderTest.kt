package dev.aitris.game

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
import dev.aitris.engine.ActivePiece
import dev.aitris.engine.Board
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.GameStatus
import dev.aitris.engine.PieceType
import dev.aitris.engine.Rotation
import dev.aitris.ui.theme.DuskPalette
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pixel tests of the base well: grid, border, locked blocks, highlight band and ghost outline.
 * They draw [Playfield] with [DuskPalette] and no flash, and compare screenshot pixels with
 * literals from APP.md sections 4 and 5. The expected colors are written out here on purpose and
 * are never read from [DuskPalette], so a wrong palette entry fails these tests.
 *
 * Board row `y` is drawn at screen row `19 - y`. Screen row `r` and column `c` are written as
 * `(c, r)` in the helpers. Every check that a shape is drawn also checks the cells around it, so
 * a shape moved by one cell fails. Samples are cell centres, or points inside a feature at least
 * one pixel from its edges. Colour tolerance is 0.02 per channel. A one-pixel grid line may be
 * split over two pixels when its position is fractional, so grid lines are measured as ink (the
 * coverage summed over the pixels around the line) instead of one pixel.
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
        val rowMid = centre(well, col = 0, row = 10).y

        assertNear(WELL_BACKGROUND, pixel(well, centre(well, col = 4, row = 10)), TOLERANCE, "empty cell")

        // Every interior cell boundary: 9 vertical lines and 19 horizontal lines.
        for (i in 1 until Board.WIDTH) {
            assertInk(inkAroundX(well, x = i * cell, y = rowMid), "vertical grid line $i")
        }
        val colMid = centre(well, col = 4, row = 0).x
        for (j in 1 until Board.VISIBLE_HEIGHT) {
            assertInk(inkAroundY(well, y = j * cell, x = colMid), "horizontal grid line $j")
        }

        // The border is a 2 dp stroke centred on the well edge, so 1 dp of it is visible inside.
        // Sample on the visible stroke, then just past it (on the middle row, clear of grid lines).
        assertNear(WELL_BORDER, pixel(well, Sample(dp(0.5f), rowMid)), TOLERANCE, "well border, on the stroke")
        assertNear(WELL_BACKGROUND, pixel(well, Sample(dp(1.5f), rowMid)), TOLERANCE, "just past the border")
    }

    @Test
    fun lockedCellIsDrawnInItsColor() {
        val well = capture(snapshotOf(board = lockedO(x = 4, y = 4)))
        val cell = well.width / 10f

        // The O at board (4, 4) and (4, 5) fills screen rows 14 and 15 in columns 4 and 5.
        for (row in 14..15) {
            for (col in 4..5) {
                assertNear(PIECE_O, pixel(well, centre(well, col, row)), TOLERANCE, "locked O at column $col, row $row")
            }
        }
        // Lower part of a cell, below the highlight band.
        val lower = Sample(x = 4.5f * cell, y = (15f + 0.75f) * cell)
        assertNear(PIECE_O, pixel(well, lower), TOLERANCE, "locked O, lower part of the cell")

        // The cells beside, above and below the O are background (catches a block drawn one cell off).
        for (row in 14..15) {
            for (col in listOf(3, 6)) {
                assertNear(WELL_BACKGROUND, pixel(well, centre(well, col, row)), TOLERANCE, "beside the O, column $col row $row")
            }
        }
        for (col in 4..5) {
            for (row in listOf(13, 16)) {
                assertNear(WELL_BACKGROUND, pixel(well, centre(well, col, row)), TOLERANCE, "above or below the O, column $col row $row")
            }
        }

        // Inset gap between the two neighbouring blocks of the O, 0.03 cell left of the shared
        // boundary (the gap is 0.12 cell wide). The grid line sits on that boundary, so at small
        // cells (160 dpi, 20 px) it covers half of this pixel: the expected colour is background
        // with the grid line's contribution allowed (GAP_TOLERANCE). A missing inset fills the gap
        // with the yellow block, which is far outside that tolerance.
        val gap = Sample(x = (5f - 0.03f) * cell, y = (15f + 0.5f) * cell)
        assertNear(WELL_BACKGROUND, pixel(well, gap), GAP_TOLERANCE, "gap between neighbouring blocks")

        // Doubled inset: the first pixel that is fully inside the body (0.06 cell) must be the block
        // colour. With the inset doubled (0.12 cell) that pixel is mostly background at any density.
        val bodyEdge = ceil(BLOCK_INSET * cell)
        val firstFullPixel = Sample(x = 4f * cell + bodyEdge + 0.5f, y = (15f + 0.5f) * cell)
        assertNear(PIECE_O, pixel(well, firstFullPixel), TOLERANCE, "inset is not doubled")

        // Rounded corner: the bottom-left corner of the lower-left cell. The point is 0.08 cell in
        // from both edges, which is outside the 0.18 cell corner radius, so it is background.
        val corner = Sample(x = (4f + 0.08f) * cell, y = (15f + 0.92f) * cell)
        assertNear(WELL_BACKGROUND, pixel(well, corner), TOLERANCE, "rounded-off block corner")
    }

    /** A junk row with a T in its hole, on a well that holds nothing else. */
    @Test
    fun junkIsGreyAndAPieceInItsHoleKeepsItsColour() {
        val well = capture(snapshotOf(board = Board.fromText("XXXTXXXXX.")))

        for (col in listOf(0, 2, 4, 8)) {
            assertNear(JUNK, pixel(well, centre(well, col, 19)), TOLERANCE, "junk in column $col")
        }
        assertNear(PIECE_T, pixel(well, centre(well, 3, 19)), TOLERANCE, "the T in the junk row")
        assertNear(WELL_BACKGROUND, pixel(well, centre(well, 9, 19)), TOLERANCE, "the free cell of the row")
        assertNear(WELL_BACKGROUND, pixel(well, centre(well, 0, 18)), TOLERANCE, "above the junk")
    }

    @Test
    fun highlightBandUsesTheSpecAlpha() {
        val well = capture(snapshotOf(board = lockedO(x = 4, y = 4)))
        val cell = well.width / 10f
        // The band covers the top 35% of the body, which starts 6% into the cell. 20% of the cell
        // lies inside it, so the sample is at least 1 px from the band edges at any density.
        val band = Sample(x = 4.5f * cell, y = (15f + 0.2f) * cell)
        assertNear(PIECE_O.mix(WHITE, HIGHLIGHT_ALPHA), pixel(well, band), TOLERANCE, "highlight band")
    }

    @Test
    fun ghostIsDrawnAsOutlineNotFill() {
        val well = capture(ghostSnapshot(), showGhost = true)
        val cell = well.width / 10f

        // Ghost O at board (4, 0) and (4, 1): screen rows 18 and 19, columns 4 and 5. Outline only.
        for (row in 18..19) {
            for (col in 4..5) {
                assertNear(WELL_BACKGROUND, pixel(well, centre(well, col, row)), TOLERANCE, "ghost cell not filled, column $col row $row")
            }
        }
        // Outline: a stroke 8% of the cell wide, centred on the body edge 6% into the cell. Sample
        // its middle on the left edge of the ghost cells in both rows.
        for (row in 18..19) {
            val outline = Sample(x = (4f + 0.06f) * cell, y = (row + 0.5f) * cell)
            assertNear(WELL_BACKGROUND.mix(PIECE_O, GHOST_ALPHA), pixel(well, outline), TOLERANCE, "ghost outline, row $row")
        }
        // Cells beside and above the ghost are background.
        for (row in 18..19) {
            for (col in listOf(3, 6)) {
                assertNear(WELL_BACKGROUND, pixel(well, centre(well, col, row)), TOLERANCE, "beside the ghost, column $col row $row")
            }
        }
        for (col in 4..5) {
            assertNear(WELL_BACKGROUND, pixel(well, centre(well, col, 17)), TOLERANCE, "above the ghost, column $col")
        }
    }

    /** APP.md section 4: every ghost stands out at least 3 to 1 from the well, and stays an outline. */
    @Test
    fun theGhostOfEveryPieceCanBeSeen() {
        for (type in PieceType.entries) {
            val ghost = ActivePiece(type, Rotation.SPAWN, 4, 0)
            val well = capture(snapshotOf(active = ActivePiece(type, Rotation.SPAWN, 4, 10), ghost = ghost))
            val cell = well.width / 10f
            val leftmost = ghost.cells().minBy { it.x }
            val row = Board.VISIBLE_HEIGHT - 1 - leftmost.y
            val outline = Sample(x = (leftmost.x + BLOCK_INSET) * cell, y = (row + 0.5f) * cell)

            val contrast = contrast(pixel(well, outline), WELL_BACKGROUND)

            assertTrue("ghost of $type: $contrast to 1", contrast >= MIN_SCREEN_CONTRAST)
            assertNear(WELL_BACKGROUND, pixel(well, centre(well, leftmost.x, row)), TOLERANCE, "ghost of $type is hollow")
        }
    }

    @Test
    fun borderIsDrawnAboveBlocks() {
        // At 40 dp the block inset is 0.24 dp, so the block reaches under the 1 dp visible border,
        // and a border drawn first would be covered by the block. At 200 dp the block is clear of it.
        val well = capture(snapshotOf(board = lockedO(x = 0, y = 10)), size = SMALL_WELL)
        val cell = well.width / 10f
        // Sample x is the middle of the overlap, between the block inset (0.24 dp) and the border
        // edge (1 dp): 0.62 dp. It is taken from the density the Canvas renders at, so it is the same
        // feature at any display density (pixel floor is the pixel that contains the point).
        val row = (9f + 0.5f) * cell
        assertNear(WELL_BORDER, pixel(well, Sample(dp(0.62f), row)), TOLERANCE, "border over block")
    }

    @Test
    fun showGhostFalseHidesGhostPixels() {
        val shown = capture(ghostSnapshot(), showGhost = true)
        val cell = shown.width / 10f
        for (row in 18..19) {
            val outline = Sample(x = (4f + 0.06f) * cell, y = (row + 0.5f) * cell)
            assertNear(WELL_BACKGROUND.mix(PIECE_O, GHOST_ALPHA), pixel(shown, outline), TOLERANCE, "ghost shown, row $row")
        }

        val hidden = capture(ghostSnapshot(), showGhost = false)
        for (row in 18..19) {
            for (col in 4..5) {
                assertNear(WELL_BACKGROUND, pixel(hidden, centre(hidden, col, row)), TOLERANCE, "ghost hidden, column $col row $row")
            }
            val outline = Sample(x = (4f + 0.06f) * cell, y = (row + 0.5f) * cell)
            assertNear(WELL_BACKGROUND, pixel(hidden, outline), TOLERANCE, "ghost outline hidden, row $row")
        }
        // The active O at board (4, 10) and (4, 11) covers screen rows 8 and 9 in columns 4 and 5.
        for (row in 8..9) {
            for (col in 4..5) {
                assertNear(PIECE_O, pixel(hidden, centre(hidden, col, row)), TOLERANCE, "active piece, column $col row $row")
            }
        }
        assertNear(WELL_BACKGROUND, pixel(hidden, centre(hidden, col = 4, row = 10)), TOLERANCE, "above the active piece")
        assertNear(WELL_BACKGROUND, pixel(hidden, centre(hidden, col = 4, row = 7)), TOLERANCE, "below the active piece")
        assertNear(WELL_BACKGROUND, pixel(hidden, centre(hidden, col = 3, row = 8)), TOLERANCE, "beside the active piece")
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
        Playfield(
            snapshot = { snapshot.value },
            palette = DuskPalette,
            modifier = Modifier.size(wellSize.value),
            showGhost = showGhost.value,
            flash = { null },
            flashAgeMs = { 0f },
        )
    }

    /**
     * Converts dp to pixels at the density the well renders at. This test does not override
     * LocalDensity, so [composeRule] density is the density the Canvas draws at (checked with
     * `wm density`). Converting with it keeps every sample on the same feature at any display
     * density, so the same test passes at the emulator density and at an overridden one.
     */
    private fun dp(value: Float): Float = value * composeRule.density.density

    private fun pixel(bitmap: Bitmap, sample: Sample): Rgb {
        val argb = bitmap.getPixel(floor(sample.x).toInt(), floor(sample.y).toInt())
        return Rgb(AndroidColor.red(argb) / 255f, AndroidColor.green(argb) / 255f, AndroidColor.blue(argb) / 255f)
    }

    /** The screen position of the centre of board column [col] and screen row [row]. */
    private fun centre(bitmap: Bitmap, col: Int, row: Int): Sample {
        val cell = bitmap.width / 10f
        return Sample((col + 0.5f) * cell, (row + 0.5f) * cell)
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

    /** The WCAG contrast of [lighter] against [darker]. */
    private fun contrast(lighter: Rgb, darker: Rgb): Float = (luminance(lighter) + 0.05f) / (luminance(darker) + 0.05f)

    private fun luminance(colour: Rgb): Float {
        fun linear(channel: Float) = if (channel <= 0.04045f) channel / 12.92f else ((channel + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * linear(colour.r) + 0.7152f * linear(colour.g) + 0.0722f * linear(colour.b)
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

        /** APP.md section 5, classic O and T piece colors, and junk. */
        val PIECE_O = Rgb(0xF0 / 255f, 0xF0 / 255f, 0x00 / 255f)
        val PIECE_T = Rgb(0xA0 / 255f, 0x00 / 255f, 0xF0 / 255f)
        val JUNK = Rgb(0x8E / 255f, 0x8E / 255f, 0x98 / 255f)
        val WHITE = Rgb(1f, 1f, 1f)

        /** APP.md section 4: the highlight is white at 0.18, the ghost outline is its colour at 0.5. */
        const val HIGHLIGHT_ALPHA = 0.18f
        const val GHOST_ALPHA = 0.5f

        /** Colour tolerance per channel, from the issue. */
        const val TOLERANCE = 0.02f

        /**
         * Tolerance for the inset gap sample only. A grid line is at most 0.051 away from the well
         * background in any channel, and at 160 dpi it covers half of the sampled pixel. A missing
         * inset puts the yellow block (0.84 away) in the gap, so it still fails.
         */
        const val GAP_TOLERANCE = 0.08f

        /** APP.md section 4: block inset is 6% of the cell on each side. */
        const val BLOCK_INSET = 0.06f

        /** 3 to 1, less what rounding a pixel to 8 bits can take away. */
        const val MIN_SCREEN_CONTRAST = 2.97f

        /** Total ink of a one-pixel line is 1; splitting over neighbours keeps the sum near 1. */
        const val INK_TOLERANCE = 0.25f
    }
}
