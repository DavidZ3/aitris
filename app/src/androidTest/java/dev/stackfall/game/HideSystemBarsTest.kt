package dev.stackfall.game

import android.app.Dialog
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.MainActivity
import dev.stackfall.advanceFramesUntil
import dev.stackfall.assertSystemBarsStayHidden
import dev.stackfall.awaitSystemBars
import dev.stackfall.startGameFromMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The system bars are hidden on the game screen and only there. See APP.md section 6. */
@RunWith(AndroidJUnit4::class)
class HideSystemBarsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun startOnMenuWithBars() {
        composeRule.mainClock.autoAdvance = false
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
    }

    /**
     * The app is dark, so it asks for light bar icons. This can only fail on a device in light mode
     * (the emulator's default): in dark mode the system style gives light icons too.
     */
    @Test
    fun barIconsAreLight() {
        val window = composeRule.activity.window

        composeRule.runOnUiThread {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            assertFalse("status bar icons are dark", controller.isAppearanceLightStatusBars)
            assertFalse("navigation bar icons are dark", controller.isAppearanceLightNavigationBars)
        }
    }

    @Test
    fun barsAreHiddenOnTheGameScreen() {
        composeRule.startGameFromMenu()

        composeRule.awaitSystemBars(composeRule.activity, visible = false)
    }

    /** With the default behavior a swipe would bring the bars back to stay. */
    @Test
    fun aSwipeShowsTheBarsOnlyForAMoment() {
        composeRule.startGameFromMenu()
        composeRule.awaitSystemBars(composeRule.activity, visible = false)
        val window = composeRule.activity.window

        val behavior = composeRule.runOnUiThread {
            WindowCompat.getInsetsController(window, window.decorView).systemBarsBehavior
        }

        assertEquals(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE, behavior)
    }

    @Test
    fun barsAreShownAgainOnTheMenu() {
        composeRule.startGameFromMenu()
        composeRule.awaitSystemBars(composeRule.activity, visible = false)

        // Back pauses a running game, so it takes a second Back to reach the menu.
        composeRule.mainClock.advanceTimeBy(OPENED_MS)
        pressBack()
        composeRule.advanceFramesUntil("the pause overlay") {
            composeRule.onAllNodesWithText("Resume").fetchSemanticsNodes().isNotEmpty()
        }
        pressBack()
        composeRule.advanceFramesUntil("the menu") {
            runCatching { composeRule.onNodeWithText("Play").assertExists() }.isSuccess
        }

        composeRule.awaitSystemBars(composeRule.activity, visible = true)
    }

    @Test
    fun barsAreHiddenAgainAfterADialogTookFocus() {
        val activity = composeRule.activity
        composeRule.startGameFromMenu()
        composeRule.awaitSystemBars(activity, visible = false)

        val dialog = composeRule.runOnUiThread { Dialog(activity).apply { show() } }
        composeRule.advanceFramesUntil("the dialog's focus") {
            composeRule.runOnUiThread { !activity.hasWindowFocus() }
        }
        composeRule.runOnUiThread {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
        composeRule.awaitSystemBars(activity, visible = true)
        composeRule.runOnUiThread { dialog.dismiss() }

        composeRule.awaitSystemBars(activity, visible = false)
    }

    private fun pressBack() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
    }

    private companion object {
        /** Longer than the transition from the menu, after which the game is running. */
        const val OPENED_MS = 1_000L
    }
}

/** The activity is found behind context wrappers, and a context without one is left alone. */
@RunWith(AndroidJUnit4::class)
class HideSystemBarsContextTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** Two screens overlap during a transition: the one that leaves must not show the bars. */
    @Test
    fun barsStayHiddenUntilTheLastCallerLeaves() {
        var first by mutableStateOf(true)
        var second by mutableStateOf(false)
        composeRule.setContent {
            if (first) HideSystemBars()
            if (second) HideSystemBars()
        }
        composeRule.awaitSystemBars(composeRule.activity, visible = false)
        second = true
        composeRule.waitForIdle()

        first = false
        composeRule.waitForIdle()

        composeRule.assertSystemBarsStayHidden(composeRule.activity)
        second = false
        composeRule.awaitSystemBars(composeRule.activity, visible = true)
    }

    @Test
    fun hidesTheBarsOfAWrappedActivity() {
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides ContextThemeWrapper(composeRule.activity, 0)) {
                HideSystemBars()
            }
        }

        composeRule.awaitSystemBars(composeRule.activity, visible = false)
    }

    @Test
    fun doesNothingWithoutAnActivity() {
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides composeRule.activity.applicationContext) {
                HideSystemBars()
            }
        }
        composeRule.waitForIdle()

        composeRule.awaitSystemBars(composeRule.activity, visible = true)
    }
}
