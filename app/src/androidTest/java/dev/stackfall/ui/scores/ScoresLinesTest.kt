package dev.stackfall.ui.scores

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.data.HighScore
import dev.stackfall.data.HighScoreStore
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The wording of the line counts in the Marathon table. */
@RunWith(AndroidJUnit4::class)
class ScoresLinesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun aRowOfOneLineSaysLine() {
        val store = object : HighScoreStore {
            override val scores = flowOf((0..2).map { HighScore(score = 300L - it, level = 1, lines = it, epochMillis = 0) })
            override suspend fun submit(score: HighScore): Int? = null
        }
        composeRule.setContent { ScoresScreen(onBack = {}, store = store) }

        composeRule.onNodeWithText("0 lines", substring = true).assertExists()
        composeRule.onNodeWithText("1 line", substring = true).assertExists()
        composeRule.onNodeWithText("1 lines", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("2 lines", substring = true).assertExists()
    }
}
