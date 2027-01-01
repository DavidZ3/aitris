package dev.aitris.game

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.GameConfig
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.DuskPalette
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The next pieces beside the board: which, in what order, and what a screen reader hears. Nothing here
 * depends on where they stand or how large they are.
 */
@RunWith(AndroidJUnit4::class)
class NextPiecesTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })

    private fun showGame(place: NextPieces) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            GameScreen(onQuit = {}, viewModel = viewModel, settings = GameSettings(nextPieces = place))
        }
        advance()
    }

    private fun advance() {
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    private fun heard(): List<String>? = composeRule.onNodeWithTag(NEXT_COLUMN_TAG).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.ContentDescription)

    private fun sentence(): String =
        "Next pieces: " + composeRule.runOnUiThread { viewModel.state.value.next }.take(5).joinToString { it.name }

    @Test
    fun theFiveNextPiecesOfTheGameAreNamedInOrderAndFollowIt() {
        showGame(NextPieces.RIGHT)
        val first = sentence()
        assertEquals(listOf(first), heard())

        composeRule.runOnUiThread { viewModel.onInput(Input.HardDrop) }
        advance()

        assertNotEquals(first, sentence())
        assertEquals(listOf(sentence()), heard())
    }

    @Test
    fun aScreenReaderHearsTheNextPiecesOnce() {
        showGame(NextPieces.LEFT)

        // The merged tree, as a screen reader gets it: the label inside the column is cleared from it.
        val naming = composeRule.onAllNodes(
            SemanticsMatcher("names the next pieces") { node ->
                val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                texts.any { it.contains("next", ignoreCase = true) }
            },
        ).fetchSemanticsNodes()

        assertEquals(1, naming.size)
    }

    @Test
    fun fivePiecesAreDrawnFromTheTopDownInTheOrderGiven() {
        val next = listOf(PieceType.Z, PieceType.I, PieceType.T, PieceType.O, PieceType.J, PieceType.S, PieceType.L)
        composeRule.setContent { NextColumn(next, DuskPalette, Modifier.width(79.dp)) }

        val image = composeRule.onNodeWithTag(NEXT_COLUMN_TAG).captureToImage().toPixelMap()
        val fromTheTop = mutableListOf<PieceType>()
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val pixel = image[x, y]
                val type = PieceType.entries.firstOrNull { near(pixel, DuskPalette.pieces.getValue(it)) } ?: continue
                if (type !in fromTheTop) fromTheTop += type
            }
        }

        assertEquals(next.take(5), fromTheTop)
    }

    private fun near(a: Color, b: Color): Boolean =
        abs(a.red - b.red) < 0.02f && abs(a.green - b.green) < 0.02f && abs(a.blue - b.blue) < 0.02f

    private companion object {
        const val SETTLE_MS = 300L
    }
}
