package dev.aitris.game

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.PLAYFIELD_TAG
import dev.aitris.RecordingFeedback
import dev.aitris.advanceFramesUntil
import dev.aitris.awaitFullScreen
import dev.aitris.engine.Board
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameEvent
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameStatus
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.engine.SavedGame
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The line-clear flash on the real game screen: a clear played through the view model lights its row,
 * and the flash ages on the manual frame clock, also while the game is paused.
 *
 * With [SEED] the first pieces are an I and two of J, L and T, which are 4 + 3 + 3 columns wide, so
 * three hard drops side by side clear the bottom row. [SECOND_CLEAR] then fills the new bottom row.
 * The Cheese test starts from a saved game with a board of its own.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenFlashTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var viewModel = GameViewModel(configFactory = { GameConfig(seed = SEED) })
    private val feedback = RecordingFeedback()

    private fun openMarathon() {
        openGame()
        assertFirstPieces()
    }

    /** Shows the game of [viewModel] and waits until it is played and the well has its final size. */
    private fun openGame() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            GameScreen(onQuit = {}, viewModel = viewModel, createFeedback = { feedback })
        }
        composeRule.advanceFramesUntil("a shown game") { status() != GameStatus.READY }
        // A saved game comes back paused. Resumed here, it has no countdown.
        composeRule.runOnUiThread { viewModel.resume() }
        composeRule.advanceFramesUntil("a playing game") { status() == GameStatus.PLAYING }
        // The bars hide once the window has focus, which takes real time, and only in a frame after
        // that, hence the clock step. Hiding them resizes the well, so two pictures from before and
        // after could not be compared.
        composeRule.awaitFullScreen(composeRule.activity)
        advance(SETTLE_MS)
    }

    @Test
    fun aClearedRowIsLitRightAfterTheClear() {
        openMarathon()
        clear(FIRST_CLEAR, clears = 1)
        advance(TWO_FRAMES_MS)
        val lit = bottomRow()

        advance(FADED_MS)

        assertBrighter(lit, bottomRow())
    }

    @Test
    fun theFlashFadesAsItAges() {
        openMarathon()
        clear(FIRST_CLEAR, clears = 1)
        advance(TWO_FRAMES_MS)
        val early = bottomRow()

        advance(STILL_LIT_MS)

        assertBrighter(early, bottomRow())
    }

    @Test
    fun theFlashFadesWhileTheGameStaysPaused() {
        openMarathon()
        clear(FIRST_CLEAR, clears = 1)
        composeRule.runOnUiThread { viewModel.pause() }
        advance(TWO_FRAMES_MS)
        composeRule.onNodeWithText("Paused").assertExists()
        val justPaused = bottomRow()

        advance(FADED_MS)
        val later = bottomRow()
        assertEquals(GameStatus.PAUSED, status())

        // The same paused picture without a flash: play on well past the flash, then pause again.
        composeRule.runOnUiThread { viewModel.resume() }
        advance(SETTLE_MS)
        composeRule.runOnUiThread { viewModel.pause() }
        advance(SETTLE_MS)
        val unflashed = bottomRow()

        // The flash shows through the overlay, so the comparison can see one that stayed.
        assertBrighter(justPaused, unflashed)
        assertSamePicture(unflashed, later)
    }

    @Test
    fun aSecondClearOfTheSameRowStartsTheFlashAgain() {
        openMarathon()
        clear(FIRST_CLEAR, clears = 1)
        val firstAt = composeRule.mainClock.currentTime
        advance(BETWEEN_CLEARS_MS)
        clear(SECOND_CLEAR, clears = 2)
        val secondAt = composeRule.mainClock.currentTime
        assertTrue("the first flash is still up at the second clear", secondAt - firstAt < FLASH_MS)

        advance(AFTER_SECOND_CLEAR_MS)
        assertTrue("the first flash alone would be over", composeRule.mainClock.currentTime - firstAt > FLASH_MS)
        val lit = bottomRow()

        advance(FADED_MS)

        assertBrighter(lit, bottomRow())
    }

    /**
     * The lock that clears a row in Cheese also lets a junk row in from below, so the board moves up
     * under the flash. The flash stays at the height the cleared row had.
     */
    @Test
    fun theFlashStaysWhereTheRowWasWhenJunkPushesTheBoardUp() {
        viewModel = savedCheese().let { saved -> GameViewModel({ saved.config }, initialGame = saved) }
        openGame()
        assertEquals("the row to clear", CHEESE_ROWS.reversed()[CHEESE_CLEARED], wellRow(CHEESE_CLEARED))
        val rowAbove = CHEESE_ROWS.reversed()[CHEESE_CLEARED + 1]

        composeRule.runOnUiThread { listOf(Input.RotateCw, Input.HardDrop).forEach(viewModel::onInput) }
        composeRule.advanceFramesUntil("the clear") { clearedRows().isNotEmpty() }
        assertEquals(listOf(listOf(CHEESE_CLEARED)), clearedRows())
        val risen = composeRule.runOnUiThread { feedback.events.filterIsInstance<GameEvent.JunkAdded>().map { it.rows } }
        assertEquals("rows that came in with the clear", listOf(1), risen)
        // One row less and one row more: what lay on the cleared row is as high as before.
        assertEquals(rowAbove.replaceRange(5, 6, "I"), wellRow(CHEESE_CLEARED + 1))
        assertEquals("the row from below the clear", CHEESE_ROWS.reversed()[CHEESE_CLEARED - 1], wellRow(CHEESE_CLEARED))

        advance(TWO_FRAMES_MS)
        val lit = wellPicture()
        advance(FADED_MS)
        val faded = wellPicture()

        for (y in 0..CHEESE_CLEARED + 2) {
            if (y == CHEESE_CLEARED) {
                assertBrighter(lit.row(y), faded.row(y))
            } else {
                assertSamePicture(faded.row(y), lit.row(y))
            }
        }
    }

    /** A Cheese game with [CHEESE_ROWS] at the bottom and an I to place, the first piece of its seed. */
    private fun savedCheese(): SavedGame {
        val saved = Game(GameConfig(seed = CHEESE_SEED, mode = GameMode.CHEESE)).also { it.start() }.save()
        val empty = List(Board.HEIGHT - CHEESE_ROWS.size) { ".".repeat(Board.WIDTH) }
        return saved.copy(boardText = (empty + CHEESE_ROWS).joinToString("\n"))
    }

    /** The cells of row [y] of the board, 0 at the bottom, as [Board.toText] writes them. */
    private fun wellRow(y: Int): String =
        composeRule.runOnUiThread { viewModel.state.value.board.toText() }.lines().reversed()[y]

    private fun assertFirstPieces() {
        val snapshot = composeRule.runOnUiThread { viewModel.state.value }
        assertEquals(FIRST_PIECES, listOf(checkNotNull(snapshot.active).type) + snapshot.next.take(2))
    }

    /** Plays [drops] in one frame, then advances until the game has reported [clears] clears, all of row 0. */
    private fun clear(drops: List<Drop>, clears: Int) {
        composeRule.runOnUiThread { drops.flatMap { it.inputs() }.forEach(viewModel::onInput) }
        composeRule.advanceFramesUntil("clear number $clears") {
            clearedRows().size >= clears
        }
        assertEquals(List(clears) { listOf(0) }, clearedRows())
    }

    /** The rows of each line clear that the screen has reported so far. */
    private fun clearedRows(): List<List<Int>> = composeRule.runOnUiThread {
        feedback.events.filterIsInstance<GameEvent.LinesCleared>().map { it.rows }
    }

    private fun advance(millis: Long) {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    /** The pixels of the bottom row of the well, as drawn on screen (with any overlay above it). */
    private fun bottomRow(): IntArray = wellPicture().row(0)

    private fun wellPicture(): Bitmap = composeRule.onNodeWithTag(PLAYFIELD_TAG).captureToImage().asAndroidBitmap()

    /**
     * The pixels of row [y] of a picture of the well, 0 at the bottom: the middle half of its height,
     * which the edges of the rows next to it do not reach.
     */
    private fun Bitmap.row(y: Int): IntArray {
        val cell = width / Board.WIDTH.toFloat()
        val top = (height - (y + 0.75f) * cell).toInt()
        val pixels = IntArray(width * (cell / 2).toInt())
        getPixels(pixels, 0, width, 0, top, width, pixels.size / width)
        return pixels
    }

    private fun assertBrighter(lit: IntArray, unlit: IntArray) {
        val gain = brightness(lit) - brightness(unlit)
        assertTrue("the row should be lit, but it is only $gain brighter", gain > MIN_BRIGHTNESS_GAIN)
    }

    private fun assertSamePicture(expected: IntArray, actual: IntArray) {
        assertEquals("row size", expected.size, actual.size)
        val worst = expected.indices.maxOf { difference(expected[it], actual[it]) }
        assertTrue("the row still differs from an unflashed one by $worst of 255", worst <= SAME_PIXEL)
    }

    /** Mean brightness of [pixels], from 0 (black) to 1 (white). */
    private fun brightness(pixels: IntArray): Double = pixels.sumOf {
        AndroidColor.red(it) + AndroidColor.green(it) + AndroidColor.blue(it)
    } / (pixels.size * 3.0 * 255.0)

    private fun difference(a: Int, b: Int): Int = maxOf(
        abs(AndroidColor.red(a) - AndroidColor.red(b)),
        abs(AndroidColor.green(a) - AndroidColor.green(b)),
        abs(AndroidColor.blue(a) - AndroidColor.blue(b)),
    )

    private fun status(): GameStatus = composeRule.runOnUiThread { viewModel.state.value.status }

    /** Turn the piece [turns] times clockwise, move it [columns] (negative is left) and hard drop it. */
    private data class Drop(val turns: Int, val columns: Int) {
        fun inputs(): List<Input> {
            val press = if (columns < 0) Input.MoveLeftPressed else Input.MoveRightPressed
            val release = if (columns < 0) Input.MoveLeftReleased else Input.MoveRightReleased
            val moves = List(abs(columns)) { listOf(press, release) }.flatten()
            return List(turns) { Input.RotateCw } + moves + Input.HardDrop
        }
    }

    private companion object {
        const val SEED = 120L
        val FIRST_PIECES = listOf(PieceType.I, PieceType.J, PieceType.L)
        /** The I to columns 0 to 3, the J to 4 to 6 and the L to 7 to 9. */
        val FIRST_CLEAR = listOf(Drop(0, -3), Drop(0, 1), Drop(0, 4))

        /** The next four pieces: together they complete the bottom row once more, and no other row. */
        val SECOND_CLEAR = listOf(Drop(0, -5), Drop(0, 1), Drop(0, 4), Drop(1, -1))

        const val CHEESE_SEED = 42L

        /** An upright I fills the hole of the topmost junk row, and no other hole. */
        val CHEESE_ROWS = listOf(
            "ZZ........",
            ".ZZ....OO.",
            "LLL....OO.",
            "XXXXX.XXXX",
            "X.XXXXXXXX",
            "XXXXXXX.XX",
            "XXX.XXXXXX",
        )

        /** The height of that row. */
        const val CHEESE_CLEARED = 3

        /** A few frames, for the screen to react. */
        const val SETTLE_MS = 100L

        /** Enough for the screen to draw what just happened, and far less than a flash lasts. */
        const val TWO_FRAMES_MS = 32L

        /** Later in the same flash: it has faded, but it has not ended. */
        const val STILL_LIT_MS = 100L

        /** Longer than a flash lasts (250 ms). */
        const val FADED_MS = 300L

        /** The wait between the two clears, short enough that the first flash is still up. */
        const val BETWEEN_CLEARS_MS = 100L

        /** Long after the first flash has ended, well inside the second. */
        const val AFTER_SECOND_CLEAR_MS = 200L

        /** How much brighter a lit row is at least, also through the pause overlay. */
        const val MIN_BRIGHTNESS_GAIN = 0.03

        /** Two drawings of the same picture may differ by rounding only. */
        const val SAME_PIXEL = 2
    }
}
