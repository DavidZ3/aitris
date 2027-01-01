package dev.aitris.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The palette of the current theme, for the screens. Static: where it is read is not tracked, and a new
 * palette recomposes everything below [AiTrisTheme] once. Dusk where there is no [AiTrisTheme]. See ADR 0025.
 */
val LocalPalette = staticCompositionLocalOf { DuskPalette }

/** The theme of the whole app: [palette] as [LocalPalette], and as the colors of the Material buttons. */
@Composable
fun AiTrisTheme(palette: Palette = DuskPalette, content: @Composable () -> Unit) {
    val scheme = remember(palette) { materialColors(palette) }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/**
 * The Material colors that our components use without being told: `primary` and `onPrimary` for a
 * button, `onSurface` and `onSurfaceVariant` for a disabled one. Everything else is Material's default.
 */
internal fun materialColors(palette: Palette): ColorScheme = darkColorScheme(
    primary = palette.button,
    onPrimary = palette.buttonText,
    onSurface = palette.text,
    onSurfaceVariant = palette.textMuted,
)
