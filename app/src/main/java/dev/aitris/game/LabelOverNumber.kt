package dev.aitris.game

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import dev.aitris.ui.theme.Palette
import kotlin.math.max
import kotlin.math.roundToInt

/** From the bottom of a label to the top of its number's digits, in dp of the design, for each place. */
internal const val HEADER_LABEL_GAP = 9f
internal const val PANEL_LABEL_GAP = 9f
internal const val RING_LABEL_GAP = 6f

private const val MEDIUM_FAMILY = "sans-serif-medium"
private const val NORMAL_FAMILY = "sans-serif"

/**
 * A muted [label] over a number of [size] sp of the design, [gap] dp of the design between the label
 * and the top of the digits. The distance is measured from the digits, not from the line box of the
 * number, whose empty room above them grows with the size. Its baseline is the number's, so that two
 * of different sizes can be set on one line. It is exactly as tall as what can be seen, from the top
 * of the label's capitals to the bottom of the digits, so that centering it centers that.
 */
@Composable
internal fun LabelOverNumber(
    label: String,
    size: Float,
    gap: Float,
    palette: Palette,
    scale: SideScale,
    modifier: Modifier = Modifier,
    alignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    labelSize: Float = 10f,
    number: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val textSize = with(density) { scale.sp(size).toPx() }
    val digits = remember(textSize) { capHeight("0", textSize, MEDIUM_FAMILY) }
    val labelTextSize = with(density) { scale.sp(labelSize).toPx() }
    val capitals = remember(labelTextSize) { capHeight("E", labelTextSize, NORMAL_FAMILY) }
    val between = with(density) { scale.dp(gap).toPx() }
    Layout(contents = listOf({ SmallLabel(label, palette, scale, labelSize) }, number), modifier = modifier) {
            (labels, numbers), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val over = labels.single().measure(loose)
        val under = numbers.single().measure(loose)
        val baseline = (capitals + between + digits).roundToInt()
        // The empty room over the label's capitals lies above this layout.
        val labelTop = capitals - over[FirstBaseline]
        val top = baseline - under[FirstBaseline]
        val width = max(over.width, under.width).coerceIn(constraints.minWidth, constraints.maxWidth)
        layout(width, baseline, mapOf(FirstBaseline to baseline)) {
            over.place(alignment.align(over.width, width, layoutDirection), labelTop)
            under.place(alignment.align(under.width, width, layoutDirection), top)
        }
    }
}

/** The number in a [LabelOverNumber], of [size] sp of the design. */
@Composable
internal fun SideNumberText(value: String, size: Float, palette: Palette, scale: SideScale, modifier: Modifier = Modifier) {
    Text(
        value,
        modifier = modifier,
        color = palette.text,
        fontSize = scale.sp(size),
        lineHeight = scale.sp(size * 1.2f),
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        style = TextStyle(fontFeatureSettings = "tnum"),
    )
}

/** The muted label over a number. */
@Composable
private fun SmallLabel(text: String, palette: Palette, scale: SideScale, size: Float) {
    Text(
        text,
        color = palette.textMuted,
        fontSize = scale.sp(size),
        lineHeight = scale.sp(14f),
        letterSpacing = scale.sp(0.5f),
        maxLines = 1,
        softWrap = false,
    )
}

/** How far [glyph] reaches above its baseline, in pixels, at [textSize] pixels of the system font [family]. */
private fun capHeight(glyph: String, textSize: Float, family: String): Int {
    val paint = Paint()
    paint.textSize = textSize
    paint.typeface = Typeface.create(family, Typeface.NORMAL)
    val bounds = Rect()
    paint.getTextBounds(glyph, 0, 1, bounds)
    return -bounds.top
}
