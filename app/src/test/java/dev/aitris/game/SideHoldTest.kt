package dev.aitris.game

import dev.aitris.data.NoGameRecords
import dev.aitris.engine.GameConfig
import dev.aitris.engine.Input
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.DuskPalette
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/** What the hold panel beside the board shows. */
@OptIn(ExperimentalCoroutinesApi::class)
class SideHoldTest {

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun itFollowsTheHeldPieceAndWhetherHoldIsAvailable() {
        val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) }, records = NoGameRecords)
        var now = 0L
        fun play(input: Input) {
            viewModel.onInput(input)
            now += FRAME_NANOS
            viewModel.advanceFrame(now)
        }
        viewModel.start()
        viewModel.advanceFrame(now)
        assertEquals(SideHold(null, true), viewModel.state.value.toSideHold())
        val first = viewModel.state.value.active!!.type

        play(Input.Hold)
        assertEquals(SideHold(first, false), viewModel.state.value.toSideHold())

        play(Input.HardDrop)
        assertEquals(SideHold(first, true), viewModel.state.value.toSideHold())
    }

    @Test
    fun anEmptyHoldHasNoBlocks() {
        assertEquals(emptyList(), holdBlocks(null, true, WIDTH, DuskPalette))
    }

    @Test
    fun theHeldPieceIsFullAndDimmedWhileHoldIsNotAvailable() {
        for (type in PieceType.entries) {
            for ((available, alpha) in listOf(true to 1f, false to 0.35f)) {
                val blocks = holdBlocks(type, available, WIDTH, DuskPalette)

                assertEquals(4, blocks.size)
                for (block in blocks) {
                    assertEquals(alpha, block.color.alpha, 0.01f, "$type, available $available")
                    assertTrue(block.color.copy(alpha = 1f) == DuskPalette.pieces.getValue(type))
                }
            }
        }
    }

    private companion object {
        const val FRAME_NANOS = 16_000_000L
        const val WIDTH = 60f
    }
}
