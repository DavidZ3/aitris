package dev.stackfall.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.ui.theme.DuskPalette
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The pause overlay alone, over something clickable that must get none of its touches. */
@RunWith(AndroidJUnit4::class)
class PauseOverlayTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var resumes = 0
    private var restarts = 0
    private var quits = 0
    private var clicksBehind = 0

    @Before
    fun showOverlay() {
        composeRule.setContent {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().testTag("behind").clickable { clicksBehind++ })
                PauseOverlay(
                    palette = DuskPalette,
                    onResume = { resumes++ },
                    onRestart = { restarts++ },
                    onQuit = { quits++ },
                )
            }
        }
    }

    @Test
    fun resumeCallsOnlyOnResume() {
        composeRule.onNodeWithText("Resume").performClick()

        assertCalls(resumes = 1, restarts = 0, quits = 0)
    }

    @Test
    fun restartCallsOnlyOnRestart() {
        composeRule.onNodeWithText("Restart").performClick()

        assertCalls(resumes = 0, restarts = 1, quits = 0)
    }

    @Test
    fun quitCallsOnlyOnQuit() {
        composeRule.onNodeWithText("Quit to menu").performClick()

        assertCalls(resumes = 0, restarts = 0, quits = 1)
    }

    @Test
    fun showsTheTitleAndButtonsOfTheSpecWidth() {
        composeRule.onNodeWithText("Paused").assertExists()
        for (label in listOf("Resume", "Restart", "Quit to menu")) {
            composeRule.onNodeWithText(label).assertWidthIsEqualTo(200.dp)
        }
    }

    @Test
    fun touchesBesideTheButtonsDoNotReachWhatIsUnderneath() {
        // The corners and the title: everywhere the overlay covers, not only its middle.
        composeRule.onRoot().performTouchInput {
            click(Offset(1f, 1f))
            advanceEventTime(500L)
            click(Offset(width - 2f, height - 2f))
        }
        composeRule.onNodeWithText("Paused").performTouchInput { click() }
        composeRule.waitForIdle()

        assertEquals(0, clicksBehind)
        assertCalls(resumes = 0, restarts = 0, quits = 0)
    }

    private fun assertCalls(resumes: Int, restarts: Int, quits: Int) {
        composeRule.waitForIdle()
        assertEquals("onResume", resumes, this.resumes)
        assertEquals("onRestart", restarts, this.restarts)
        assertEquals("onQuit", quits, this.quits)
        assertEquals("clicks behind", 0, clicksBehind)
    }
}
