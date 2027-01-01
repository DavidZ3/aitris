package dev.aitris.ui.theme

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every color on the screen comes from the palette of the theme (ADR 0025). While there is one theme a
 * color from elsewhere looks right, so this reads the sources of the app, all but `ui/theme`.
 *
 * Comments are cut out with a pattern that knows no strings, so it misses the code after a string that
 * contains the start of one, such as a web address.
 */
class ColorSourcesTest {

    /** Path below `dev/aitris` to code, without comments. */
    private val sources: Map<String, String> = File("src/main/java/dev/aitris").let { root ->
        root.walk()
            .filter { it.extension == "kt" }
            .associate { it.relativeTo(root).invariantSeparatorsPath to it.readText().replace(COMMENT, "") }
            .filterKeys { !it.startsWith("ui/theme/") }
    }

    @Test
    fun onlyTheThemeNamesDusk() {
        val found = sources.filterValues { "DuskPalette" in it }.keys

        assertEquals(emptySet(), found, "Read LocalPalette.current instead of DuskPalette.")
    }

    /**
     * A color that belongs to a theme goes into `Palette`. One that does not is listed here with its
     * reason. `MaterialTheme.colorScheme` counts too: most of it is Material's default in every theme.
     */
    @Test
    fun noColorIsWrittenOutExceptThese() {
        val allowed = mapOf(
            // The system bars are see-through in every theme.
            "MainActivity.kt" to listOf("Color.TRANSPARENT", "Color.TRANSPARENT"),
            // The highlight brightens the color of any block.
            "game/BlockPainter.kt" to listOf("Color.White"),
            // The flash of a cleared row.
            "game/Playfield.kt" to listOf("Color.White"),
        )

        val found = sources.mapValues { (_, code) -> COLOR.findAll(code).map { it.value }.toList() }
        assertEquals(
            allowed,
            found.filterValues { it.isNotEmpty() },
            "Take the color from LocalPalette.current, or list it here with its reason.",
        )
    }

    /**
     * Before you add one: look up the colors it takes by itself, in every state (off, disabled, selected).
     * Pass them from the palette, or see that `materialColors` in `Theme.kt` has them.
     */
    @Test
    fun onlyTheseMaterialComponentsAreUsed() {
        val looked = setOf(
            // Their colors come from `materialColors`.
            "Button", "ButtonDefaults", "TextButton",
            // Their colors are passed where they are used.
            "HorizontalDivider", "PrimaryTabRow", "RadioButton", "RadioButtonDefaults", "Switch", "SwitchDefaults",
            "Tab", "TabRowDefaults", "Text",
            // No colors. `MaterialTheme.colorScheme` has some: see the test above.
            "ExperimentalMaterial3Api", "LocalMinimumInteractiveComponentSize", "LocalTextStyle", "MaterialTheme",
        )

        val used = sources.values.flatMap { code -> MATERIAL.findAll(code).map { it.groupValues[1] } }
        assertEquals(looked, used.toSet(), "Look up the colors of a new component first, see the comment on this test.")
    }

    private companion object {
        val COMMENT = Regex("""/\*.*?\*/|//[^\n]*""", RegexOption.DOT_MATCHES_ALL)

        /**
         * `Color(...)`, a constant or function such as `Color.Red` or `Color.hsv`, and `colorScheme`. Not
         * `Color` as a type.
         */
        val COLOR = Regex("""\bColor(\.\w+|\s*\()|\bcolorScheme\b""")
        val MATERIAL = Regex("""androidx\.compose\.material3\.([\w*]+)""")
    }
}
