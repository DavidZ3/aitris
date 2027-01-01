package dev.aitris.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.Palette

/**
 * What the top bar shows, and nothing that changes in every frame: two equal states draw the same
 * bar. `next` holds only the pieces that have a preview.
 */
internal data class TopBarState(
    val hold: PieceType?,
    val holdAvailable: Boolean,
    val next: List<PieceType>,
    val score: Long,
    val level: Int,
    val lines: Int,
    val mode: GameMode,
    val linesLeft: Int? = null,
)

/** The part of this snapshot that the top bar shows. */
internal fun GameSnapshot.toTopBarState() = TopBarState(
    hold = hold,
    holdAvailable = holdAvailable,
    next = next.take(NEXT_PREVIEW_SIZES.size),
    score = score,
    level = level,
    lines = lines,
    mode = mode,
    linesLeft = linesLeft,
)

/**
 * HOLD on the left, the HUD in the middle, then the next pieces and the pause button. In a Sprint the
 * HUD shows the time: [elapsedMs] is passed on to it unread, so that the bar does not recompose with it.
 *
 * Nothing in the bar grows with a font scale above 1, because the bar has no room for that.
 */
@Composable
internal fun TopBar(
    state: TopBarState,
    palette: Palette,
    modifier: Modifier = Modifier,
    elapsedMs: () -> Long = { 0L },
    onPause: () -> Unit = {},
) {
    WithoutLargerFonts {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.width(HOLD_WIDTH), horizontalAlignment = Alignment.CenterHorizontally) {
                TopBarLabel("HOLD", palette)
                PiecePreview(
                    type = state.hold,
                    palette = palette,
                    dimmed = !state.holdAvailable,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .testTag("holdPreview"),
                )
            }
            Hud(
                score = state.score,
                level = state.level,
                lines = state.lines,
                palette = palette,
                modifier = Modifier.weight(1f),
                timeMs = elapsedMs.takeIf { state.mode == GameMode.SPRINT },
                linesLeft = state.linesLeft,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TopBarLabel("NEXT", palette)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    NEXT_PREVIEW_SIZES.forEachIndexed { index, size ->
                        PiecePreview(
                            type = state.next.getOrNull(index),
                            palette = palette,
                            dimmed = false,
                            modifier = Modifier
                                .size(size)
                                .testTag("next$index"),
                        )
                    }
                }
            }
            PauseButton(palette, onPause)
        }
    }
}

/** Shows [content] at a font scale of at most 1. A smaller scale stays as it is. */
@Composable
private fun WithoutLargerFonts(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val capped = Density(density.density, density.fontScale.coerceAtMost(1f))
    CompositionLocalProvider(LocalDensity provides capped, content = content)
}

/** The pause button at the end of the top bar. */
@Composable
private fun PauseButton(palette: Palette, onPause: () -> Unit) {
    Box(
        Modifier
            .size(PAUSE_BUTTON_SIZE)
            .testTag("pauseButton")
            .clickable { onPause() }
            .semantics { contentDescription = "Pause" },
        contentAlignment = Alignment.Center,
    ) {
        Text("II", color = palette.text, fontSize = 18.sp)
    }
}

/** A 10.sp label with a tight line, so a 44.dp preview still fits under it in the top bar. */
@Composable
private fun TopBarLabel(text: String, palette: Palette) {
    Text(text, color = palette.textMuted, fontSize = 10.sp, lineHeight = 14.sp)
}

/** Height of the top bar, set by the screen. */
internal val TOP_BAR_HEIGHT = 60.dp
private val HOLD_WIDTH = 44.dp
private val PAUSE_BUTTON_SIZE = 40.dp

/** Edge lengths of the next previews: the piece that spawns next is the largest. */
private val NEXT_PREVIEW_SIZES = listOf(44.dp, 30.dp, 30.dp)
