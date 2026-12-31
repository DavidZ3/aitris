package dev.stackfall.game

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.engine.Board
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.PieceType
import dev.stackfall.ui.theme.DuskPalette
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pixel tests of the pieces in the top bar: which piece each preview shows and when HOLD is dimmed.
 * The colors are literals from APP.md sections 4 and 5, not read from [DuskPalette].
 */
@RunWith(AndroidJUnit4::class)
class TopBarPiecesTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val snapshot = mutableStateOf(snapshotOf(holdAvailable = true))

    @Before
    fun showTopBar() {
        composeRule.setContent {
            Box(Modifier.background(DuskPalette.background)) {
                TopBar(snapshot.value.toTopBarState(), DuskPalette, Modifier.width(368.dp).height(60.dp))
            }
        }
    }

    @Test
    fun nextShowsTheFirstThreePiecesInOrder() {
        assertShows("next0", PieceType.I, I_COLOR)
        assertShows("next1", PieceType.O, O_COLOR)
        assertShows("next2", PieceType.T, T_COLOR)
    }

    @Test
    fun holdIsAtFullColorWhileHoldIsAvailable() {
        assertShows("holdPreview", PieceType.J, J_COLOR)
    }

    @Test
    fun holdIsDimmedWhenHoldIsUnavailable() {
        snapshot.value = snapshotOf(holdAvailable = false)

        assertShows("holdPreview", PieceType.J, BACKGROUND.mix(J_COLOR, DIMMED_ALPHA))
    }

    /** Every cell of [type] in the preview tagged [tag] has [color], sampled below the highlight band. */
    private fun assertShows(tag: String, type: PieceType, color: Rgb) {
        composeRule.waitForIdle()
        val bitmap = composeRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val cell = bitmap.width / 4f
        for (origin in previewCellOrigins(type, bitmap.width.toFloat())) {
            val sample = origin + Offset(cell * 0.5f, cell * 0.7f)
            val argb = bitmap.getPixel(sample.x.toInt(), sample.y.toInt())
            val actual = Rgb(AndroidColor.red(argb) / 255f, AndroidColor.green(argb) / 255f, AndroidColor.blue(argb) / 255f)
            val difference = maxOf(abs(color.r - actual.r), abs(color.g - actual.g), abs(color.b - actual.b))
            assertTrue("$tag, $type at $sample: expected $color, got $actual", difference <= TOLERANCE)
        }
    }

    private fun snapshotOf(holdAvailable: Boolean) = GameSnapshot(
        status = GameStatus.PLAYING,
        board = Board.empty(),
        active = null,
        ghost = null,
        hold = PieceType.J,
        holdAvailable = holdAvailable,
        next = listOf(PieceType.I, PieceType.O, PieceType.T, PieceType.S, PieceType.Z),
        score = 0L,
        level = 1,
        lines = 0,
        combo = 0,
        backToBack = false,
        elapsedMs = 0L,
    )

    private data class Rgb(val r: Float, val g: Float, val b: Float) {
        fun mix(to: Rgb, amount: Float) = Rgb(r + (to.r - r) * amount, g + (to.g - g) * amount, b + (to.b - b) * amount)
    }

    private companion object {
        val BACKGROUND = Rgb(0x12 / 255f, 0x13 / 255f, 0x1F / 255f)
        val I_COLOR = Rgb(0f, 0xF0 / 255f, 0xF0 / 255f)
        val O_COLOR = Rgb(0xF0 / 255f, 0xF0 / 255f, 0f)
        val T_COLOR = Rgb(0xA0 / 255f, 0f, 0xF0 / 255f)
        val J_COLOR = Rgb(0x20 / 255f, 0x60 / 255f, 1f)
        const val DIMMED_ALPHA = 0.35f
        const val TOLERANCE = 0.02f
    }
}
