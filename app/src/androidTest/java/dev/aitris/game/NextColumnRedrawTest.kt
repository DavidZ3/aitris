package dev.aitris.game

import android.view.Choreographer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.engine.GameConfig
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.DuskPalette
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The column is not drawn again when the well beside it is (APP.md section 4). Every draw reads the
 * pieces, so a list that counts its reads counts the draws.
 */
@RunWith(AndroidJUnit4::class)
class NextColumnRedrawTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val viewModel = GameViewModel(configFactory = { GameConfig(seed = 42L) })

    @Volatile
    private var wellDraws = 0

    @Volatile
    private var reads = 0

    private val next = object : AbstractList<PieceType>() {
        override val size = 5

        override fun get(index: Int): PieceType {
            reads++
            return PieceType.entries[index]
        }
    }

    @Test
    fun aMovingPieceDrawsTheWellAndNotTheColumn() {
        composeRule.setContent {
            val snapshot by viewModel.state.collectAsState()
            Column {
                Playfield(
                    snapshot = { snapshot },
                    palette = DuskPalette,
                    modifier = Modifier.size(100.dp, 200.dp),
                    flash = {
                        wellDraws++
                        null
                    },
                    flashAgeMs = { 0f },
                )
                NextColumn(next, DuskPalette, Modifier.width(79.dp))
            }
        }
        composeRule.runOnUiThread {
            viewModel.start()
            viewModel.advanceFrame(0L)
        }
        settle()
        assertTrue("the column was never drawn", reads > 0)
        val readsBefore = reads

        repeat(MOVES) {
            val drawsBefore = wellDraws
            composeRule.runOnUiThread {
                viewModel.onInput(Input.MoveLeftPressed)
                viewModel.onInput(Input.MoveLeftReleased)
                viewModel.advanceFrame((it + 1) * FRAME_NANOS)
            }
            settle()
            assertTrue("the well did not draw", wellDraws > drawsBefore)
        }

        assertEquals("the column was drawn again", readsBefore, reads)
    }

    /** Waits until a change made before the call has been drawn: two display frames after idle. */
    private fun settle() {
        composeRule.waitForIdle()
        val drawn = CountDownLatch(1)
        composeRule.runOnUiThread {
            val choreographer = Choreographer.getInstance()
            choreographer.postFrameCallback { choreographer.postFrameCallback { drawn.countDown() } }
        }
        assertTrue("no display frame", drawn.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    }

    private companion object {
        const val MOVES = 3
        const val FRAME_NANOS = 16_000_000L
        const val TIMEOUT_MS = 5_000L
    }
}
