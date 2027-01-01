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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.PieceType
import dev.aitris.ui.theme.Palette
import kotlin.math.roundToInt

/**
 * What the top bar shows, and nothing that changes in every frame: two equal states draw the same
 * bar. `next` holds only the pieces that have a preview here: none when they stand beside the board.
 */
internal data class TopBarState(
    val hold: PieceType?,
    val holdAvailable: Boolean,
    val next: List<PieceType>,
    val score: Long,
    val level: Int,
    val lines: Int,
    val linesLeft: Int? = null,
)

/** The part of this snapshot that the top bar shows. */
internal fun GameSnapshot.toTopBarState(showNext: Boolean = true) = TopBarState(
    hold = hold,
    holdAvailable = holdAvailable,
    next = if (showNext) next.take(NEXT_PREVIEW_SIZES.size) else emptyList(),
    score = score,
    level = level,
    lines = lines,
    linesLeft = linesLeft,
)

/**
 * HOLD on the left, the HUD in the middle, then the next pieces (unless [showNext] is false) and the
 * pause button. In a game with
 * a goal the HUD shows the time: [elapsedMs] is passed on to it unread, so that the bar does not recompose
 * with it.
 *
 * Nothing in the bar grows with a font scale above 1, because the bar has no room for that. Where the
 * bar is too narrow, HOLD, the HUD and NEXT are drawn smaller; the pause button keeps its size and
 * with it its touch target.
 */
@Composable
internal fun TopBar(
    state: TopBarState,
    palette: Palette,
    modifier: Modifier = Modifier,
    elapsedMs: () -> Long = { 0L },
    onPause: () -> Unit = {},
    showNext: Boolean = true,
) {
    WithoutLargerFonts {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(BAR_GAP),
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(
                Modifier.weight(1f).shrunkToFit(if (showNext) UNSCALED_WIDTH else UNSCALED_WIDTH_WITHOUT_NEXT),
                horizontalArrangement = Arrangement.spacedBy(BAR_GAP),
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
                    timeMs = elapsedMs.takeIf { state.linesLeft != null },
                    linesLeft = state.linesLeft,
                )
                if (showNext) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TopBarLabel("NEXT", palette)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(NEXT_GAP),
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
                }
            }
            PauseButton(palette, onPause)
        }
    }
}

/**
 * Lays its content out at least [UNSCALED_WIDTH] wide and, where there is less room, scales it down
 * to the room there is, at the bottom of the height it has. One measure pass, as without it; where
 * there is room, the content is left as it is.
 */
private fun Modifier.shrunkToFit(unscaledWidth: Dp) = layout { measurable, constraints ->
    val full = unscaledWidth.roundToPx()
    val scale = (constraints.maxWidth.toFloat() / full).coerceAtMost(1f)
    val placeable = measurable.measure(
        if (scale < 1f) {
            Constraints.fixed(full, (constraints.maxHeight / scale).roundToInt())
        } else {
            constraints
        },
    )
    if (scale < 1f) {
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    } else {
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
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

private val BAR_GAP = 8.dp
private val NEXT_GAP = 4.dp
private val HOLD_WIDTH = 44.dp
private val PAUSE_BUTTON_SIZE = 40.dp

/** Edge lengths of the next previews: the piece that spawns next is the largest. */
private val NEXT_PREVIEW_SIZES = listOf(44.dp, 30.dp, 30.dp)

private val NEXT_WIDTH = NEXT_PREVIEW_SIZES.fold(NEXT_GAP * (NEXT_PREVIEW_SIZES.size - 1), Dp::plus)

/**
 * Room for the longest values of every mode: a Cheese game with a score of 999999, a time of 999:59
 * and 100 rows left needs 144.dp, and this leaves 2.dp over.
 */
private val LONGEST_HUD_WIDTH = 146.dp

/** The same where the next pieces stand beside the board: HOLD and the HUD. */
private val UNSCALED_WIDTH_WITHOUT_NEXT = HOLD_WIDTH + BAR_GAP + LONGEST_HUD_WIDTH

/** The least width in which HOLD, the HUD and NEXT are drawn at their own sizes. */
private val UNSCALED_WIDTH = UNSCALED_WIDTH_WITHOUT_NEXT + BAR_GAP + NEXT_WIDTH
