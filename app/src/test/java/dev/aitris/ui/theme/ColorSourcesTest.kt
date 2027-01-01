package dev.aitris.ui.theme

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every color on the screen comes from the palette of the theme (ADR 0025). While there is one theme a
 * color from elsewhere looks right, so this reads the sources of the app, all but `ui/theme`.
 */
class ColorSourcesTest {

    /** File name to code, without comments. */
    private val sources: Map<String, String> = File("src/main/java").walk()
        .filter { it.extension == "kt" && it.parentFile.name != "theme" }
        .associate { it.name to it.readText().replace(COMMENT, "") }

    /** Screens read `LocalPalette.current`. Step 2 of #259 empties this list. */
    @Test
    fun onlyTheScreensThatAreStillToBeConvertedNameDusk() {
        val toBeConverted = setOf("AiTrisNavHost.kt", "ModePicker.kt", "ScoresScreen.kt")

        assertEquals(toBeConverted, sources.filterValues { "DuskPalette" in it }.keys)
    }

    /** A color that belongs to a theme goes into `Palette`. One that does not is listed here with its reason. */
    @Test
    fun noColorIsWrittenOutExceptThese() {
        val allowed = mapOf(
            // The system bars are see-through in every theme.
            "MainActivity.kt" to listOf("Color.TRANSPARENT", "Color.TRANSPARENT"),
            // The highlight brightens the color of any block.
            "BlockPainter.kt" to listOf("Color.White"),
            // The flash of a cleared row.
            "Playfield.kt" to listOf("Color.White"),
        )

        val found = sources.mapValues { (_, code) -> COLOR.findAll(code).map { it.value }.toList() }
        assertEquals(allowed, found.filterValues { it.isNotEmpty() })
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
            // No colors.
            "ExperimentalMaterial3Api", "LocalMinimumInteractiveComponentSize", "LocalTextStyle", "MaterialTheme",
        )

        val used = sources.values.flatMap { code -> MATERIAL.findAll(code).map { it.groupValues[1] } }
        assertEquals(looked, used.toSet())
    }

    private companion object {
        val COMMENT = Regex("""/\*.*?\*/|//[^\n]*""", RegexOption.DOT_MATCHES_ALL)

        /** `Color(...)`, and a constant or function such as `Color.Red` or `Color.hsv`. Not `Color` as a type. */
        val COLOR = Regex("""\bColor(\.\w+|\s*\()""")
        val MATERIAL = Regex("""androidx\.compose\.material3\.([\w*]+)""")
    }
}
