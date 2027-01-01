package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.GameConfig
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The layout of the setting Top, to the pixel, on the owner's density and width (384 dp). The
 * numbers were read from the screen as it was before the setting existed (commit 4259b53).
 */
@RunWith(AndroidJUnit4::class)
class TopLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun everythingIsWhereItWasBeforeTheSetting() {
        composeRule.mainClock.autoAdvance = false
        val viewModel = GameViewModel(configFactory = { GameConfig(seed = 7L) })
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(OWNER_DENSITY, 1f)) {
                Box(
                    Modifier
                        .requiredSize(384.dp, 774.dp)
                        .consumeWindowInsets(WindowInsets.safeDrawing)
                        .testTag("screen"),
                ) {
                    GameScreen(onQuit = {}, viewModel = viewModel, settings = GameSettings(nextPieces = NextPieces.TOP))
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)

        val origin = composeRule.onNodeWithTag("screen").fetchSemanticsNode().positionInRoot
        val nodes = TAGS.map { it to composeRule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode() } +
            TEXTS.map { it to composeRule.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode() }
        fun place(node: SemanticsNode): String {
            val at = node.positionInRoot - origin
            return "${at.x.roundToInt()},${at.y.roundToInt()} ${node.size.width}x${node.size.height}"
        }

        assertEquals(EXPECTED, nodes.joinToString("; ") { (name, node) -> "$name ${place(node)}" })
    }

    private companion object {
        const val OWNER_DENSITY = 2.8125f
        const val SETTLE_MS = 500L
        val TAGS = listOf("topBar", "holdPreview", "next0", "next1", "next2", "pauseButton", "gestureArea", "playfield")
        val TEXTS = listOf("HOLD", "NEXT", "SCORE", "LEVEL", "LINES")
        const val EXPECTED =
            "topBar 23,23 1034x169; " +
            "holdPreview 23,68 124x124; " +
            "next0 607,68 124x124; " +
            "next1 742,108 84x84; " +
            "next2 837,108 84x84; " +
            "pauseButton 944,79 113x113; " +
            "gestureArea 23,215 1034x1939; " +
            "playfield 55,215 970x1939; " +
            "HOLD 49,28 72x40; " +
            "NEXT 729,28 71x40; " +
            "SCORE 213,93 87x40; " +
            "LEVEL 343,93 80x40; " +
            "LINES 465,93 76x40"
    }
}
