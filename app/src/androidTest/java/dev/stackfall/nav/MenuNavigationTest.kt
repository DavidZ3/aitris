package dev.stackfall.nav

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.advanceFramesUntil
import dev.stackfall.advanceFramesUntilPlayfield
import dev.stackfall.isPlayfieldShown
import dev.stackfall.startGameFromMenu
import dev.stackfall.ui.theme.StackfallTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Each menu button opens its own screen, and back returns to the menu. The test owns the
 * [NavHostController], so every wait is on the back-stack state (the route and the number of
 * visible entries), not on a fixed number of frames. See APP.md sections 11 and 12.
 */
@RunWith(AndroidJUnit4::class)
class MenuNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController
    private lateinit var activity: ComponentActivity

    @Before
    fun hostNavigationWithControllerUnderTest() {
        composeRule.mainClock.autoAdvance = false
        activity = composeRule.activity
        composeRule.setContent {
            StackfallTheme {
                val controller = rememberNavController()
                navController = controller
                StackfallNavHost(navController = controller)
            }
        }
    }

    @Test
    fun highScoresButtonOpensScoresScreenOnly() {
        composeRule.onNodeWithText("High scores").performClick()
        awaitRoute(Routes.SCORES)

        composeRule.onNodeWithText("High scores").assertExists()
        composeRule.onNodeWithText("Back").assertExists()
        composeRule.onNodeWithText("Settings").assertDoesNotExist()
        composeRule.onNodeWithText("Play").assertDoesNotExist()
        assertFalse(composeRule.isPlayfieldShown())
    }

    @Test
    fun settingsButtonOpensSettingsScreenOnly() {
        composeRule.onNodeWithText("Settings").performClick()
        awaitRoute(Routes.SETTINGS)

        composeRule.onNodeWithText("Settings").assertExists()
        composeRule.onNodeWithText("Back").assertExists()
        composeRule.onNodeWithText("High scores").assertDoesNotExist()
        composeRule.onNodeWithText("Play").assertDoesNotExist()
        assertFalse(composeRule.isPlayfieldShown())
    }

    @Test
    fun backFromScoresReturnsToMenuAsRoot() {
        composeRule.onNodeWithText("High scores").performClick()
        awaitRoute(Routes.SCORES)
        composeRule.onNodeWithText("Back").performClick()

        awaitRoute(Routes.MENU)
        assertMenuIsRoot()
        composeRule.onNodeWithText("Stackfall").assertExists()
        composeRule.onNodeWithText("Play").assertExists()
        composeRule.onNodeWithText("Back").assertDoesNotExist()
    }

    @Test
    fun backFromSettingsReturnsToMenuAsRoot() {
        composeRule.onNodeWithText("Settings").performClick()
        awaitRoute(Routes.SETTINGS)
        composeRule.onNodeWithText("Back").performClick()

        awaitRoute(Routes.MENU)
        assertMenuIsRoot()
        composeRule.onNodeWithText("Stackfall").assertExists()
        composeRule.onNodeWithText("Play").assertExists()
        composeRule.onNodeWithText("Back").assertDoesNotExist()
    }

    @Test
    fun systemBackFromGameReturnsToMenu() {
        composeRule.startGameFromMenu()
        // Checked before back, so a missing menu is reported as such.
        assertEquals(
            "the menu should lie below the game",
            Routes.MENU,
            composeRule.runOnUiThread { navController.previousBackStackEntry?.destination?.route },
        )
        pressSystemBack()

        awaitRoute(Routes.MENU)
        assertFalse("the game should be gone after back", composeRule.isPlayfieldShown())
        assertMenuIsRoot()
        composeRule.onNodeWithText("Stackfall").assertExists()
        composeRule.onNodeWithText("Play").assertExists()
    }

    @Test
    fun systemBackFromScoresReturnsToMenuThenBackFromMenuLeavesApp() {
        composeRule.onNodeWithText("High scores").performClick()
        awaitRoute(Routes.SCORES)
        pressSystemBack()

        awaitRoute(Routes.MENU)
        assertMenuIsRoot()
        assertFalse("back on the menu must not leave the app yet", isActivityFinishing())

        pressSystemBack()
        composeRule.advanceFramesUntil("the activity to finish") { isActivityFinishing() }
    }

    @Test
    fun continueRouteShowsGame() {
        composeRule.runOnUiThread { navController.navigate(Routes.GAME_CONTINUE) }
        awaitRoute(Routes.GAME_CONTINUE)

        composeRule.advanceFramesUntilPlayfield()
        assertTrue("the continue route should show the playfield", composeRule.isPlayfieldShown())
    }

    /** Waits until [route] is the current destination and the exit transition of the previous screen has finished. */
    private fun awaitRoute(route: String) {
        composeRule.advanceFramesUntil("route $route") {
            // Waiting on a destroyed activity costs seconds per frame, so fail at once.
            if (isActivityFinishing()) {
                throw AssertionError("the app was left while waiting for route $route")
            }
            composeRule.runOnUiThread {
                navController.currentDestination?.route == route &&
                    navController.visibleEntries.value.map { it.destination.route } == listOf(route)
            }
        }
    }

    /** The menu is the only entry on the back stack, so nothing lies below it. */
    private fun assertMenuIsRoot() {
        assertNull(
            "the menu should be the root of the back stack",
            composeRule.runOnUiThread { navController.previousBackStackEntry },
        )
    }

    private fun pressSystemBack() {
        composeRule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun isActivityFinishing(): Boolean =
        composeRule.runOnUiThread { activity.isFinishing || activity.isDestroyed }
}
