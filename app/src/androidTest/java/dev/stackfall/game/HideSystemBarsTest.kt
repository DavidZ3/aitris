package dev.stackfall.game

import android.app.Dialog
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.MainActivity
import dev.stackfall.advanceFramesUntil
import dev.stackfall.awaitSystemBars
import dev.stackfall.startGameFromMenu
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

    /** The app is dark, so light bar icons, also while the system theme is light. */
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

    @Test
    fun barsAreShownAgainOnTheMenu() {
        composeRule.startGameFromMenu()
        composeRule.awaitSystemBars(composeRule.activity, visible = false)

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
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
}

/** The activity is found behind context wrappers, and a context without one is left alone. */
@RunWith(AndroidJUnit4::class)
class HideSystemBarsContextTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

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
