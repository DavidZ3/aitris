package dev.stackfall.nav

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.advanceFramesUntil
import dev.stackfall.advanceFramesUntilPlayfield
import dev.stackfall.awaitSystemBars
import dev.stackfall.chooseMode
import dev.stackfall.isPlayfieldShown
import dev.stackfall.ui.menu.MODE_PICKER_TAG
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
    private companion object {
        /** Well inside the screen transition, about the gap of a real double tap. */
        const val DOUBLE_TAP_GAP_MILLIS = 100L

        /** Longer than the double tap timeout, after which the mode picker takes taps. */
        const val AFTER_DOUBLE_TAP_MILLIS = 500L
    }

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
    fun statisticsButtonOpensTheStatisticsOnlyAndBackReturnsToTheMenu() {
        openAndSettle("Statistics", Routes.STATS)

        composeRule.onNodeWithText("Statistics").assertExists()
        composeRule.onNodeWithText("High scores").assertDoesNotExist()
        composeRule.onNodeWithText("Settings").assertDoesNotExist()
        composeRule.onNodeWithText("Play").assertDoesNotExist()

        openAndSettle("Back", Routes.MENU)
        assertMenuIsRoot()
        composeRule.onNodeWithText("Play").assertExists()
    }

    @Test
    fun doubleTapStatisticsOpensOneStatisticsScreen() {
        doubleTap("Statistics")

        assertOpenedOnce(Routes.STATS)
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
        openGame()
        // Checked before back, so a missing menu is reported as such.
        assertEquals(
            "the menu should lie below the game",
            Routes.MENU,
            composeRule.runOnUiThread { navController.previousBackStackEntry?.destination?.route },
        )
        leaveGameWithBack()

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

    @Test
    fun doubleTapBackInScoresKeepsMenu() {
        openAndSettle("High scores", Routes.SCORES)

        doubleTap("Back")

        assertMenuSurvived()
    }

    @Test
    fun doubleTapBackInSettingsKeepsMenu() {
        openAndSettle("Settings", Routes.SETTINGS)

        doubleTap("Back")

        assertMenuSurvived()
    }

    @Test
    fun secondBackTapDuringTransitionKeepsMenu() {
        openAndSettle("High scores", Routes.SCORES)

        doubleTap("Back", millisBetween = DOUBLE_TAP_GAP_MILLIS)

        assertMenuSurvived()
    }

    @Test
    fun doubleTapPlayOpensThePickerAndNoGame() {
        doubleTap("Play")

        assertPickerOnly()
    }

    @Test
    fun secondPlayTapOnThePickerChoosesNothing() {
        doubleTap("Play", millisBetween = DOUBLE_TAP_GAP_MILLIS)

        assertPickerOnly()
    }

    @Test
    fun doubleTapOnAModeOpensOneGame() {
        composeRule.onNodeWithText("Play").performClick()
        composeRule.mainClock.advanceTimeBy(AFTER_DOUBLE_TAP_MILLIS)
        composeRule.waitForIdle()

        doubleTap("Marathon")

        assertOpenedOnce(Routes.GAME)
    }

    @Test
    fun doubleTapHighScoresOpensOneScoresScreen() {
        doubleTap("High scores")

        assertOpenedOnce(Routes.SCORES)
    }

    @Test
    fun doubleTapSettingsOpensOneSettingsScreen() {
        doubleTap("Settings")

        assertOpenedOnce(Routes.SETTINGS)
    }

    @Test
    fun doubleTapQuitToMenuKeepsMenuAndOneBackLeavesApp() {
        openGame()
        composeRule.onNodeWithContentDescription("Pause").performClick()
        composeRule.advanceFramesUntil("the pause overlay") {
            composeRule.onAllNodesWithText("Quit to menu").fetchSemanticsNodes().isNotEmpty()
        }

        doubleTap("Quit to menu")

        assertMenuSurvived()
        pressSystemBack()
        composeRule.advanceFramesUntil("the activity to finish") { isActivityFinishing() }
    }

    @Test
    fun singleTapAsSoonAsEachScreenHasOpenedWorks() {
        openAndSettle("High scores", Routes.SCORES)
        openAndSettle("Back", Routes.MENU)
        openAndSettle("Settings", Routes.SETTINGS)
        openAndSettle("Back", Routes.MENU)
        openGame()
    }

    @Test
    fun singleTapAfterReturningFromBackgroundWorks() {
        openAndSettle("High scores", Routes.SCORES)

        sendToBackgroundAndReturn()

        openAndSettle("Back", Routes.MENU)
        sendToBackgroundAndReturn()
        openAndSettle("Settings", Routes.SETTINGS)
    }

    @Test
    fun singleTapWorksAfterBackgroundingDuringTransition() {
        composeRule.onNodeWithText("High scores").performClick()

        sendToBackgroundAndReturn()
        awaitRoute(Routes.SCORES)

        openAndSettle("Back", Routes.MENU)
    }

    @Test
    fun tapOnAScreenStillOpeningIsIgnored() {
        composeRule.onNodeWithText("High scores").performClick()
        composeRule.mainClock.advanceTimeBy(DOUBLE_TAP_GAP_MILLIS)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Back").performClick()

        assertEquals(
            "a screen that is still opening should not navigate",
            Routes.SCORES,
            composeRule.runOnUiThread { navController.currentDestination?.route },
        )
        awaitRoute(Routes.SCORES)
        openAndSettle("Back", Routes.MENU)
    }

    /** Taps [button] once and waits until [route] has finished opening. */
    private fun openAndSettle(button: String, route: String) {
        composeRule.onNodeWithText(button).performClick()
        awaitRoute(route)
    }

    /** "Play", then "Marathon", and waits until the game has finished opening. */
    private fun openGame() {
        composeRule.chooseMode()
        awaitRoute(Routes.GAME)
    }

    /** The picker is open on the menu and no game was started, also after it takes taps. */
    private fun assertPickerOnly() {
        composeRule.mainClock.advanceTimeBy(AFTER_DOUBLE_TAP_MILLIS)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MODE_PICKER_TAG).assertExists()
        assertFalse(composeRule.isPlayfieldShown())
        assertEquals(Routes.MENU, composeRule.runOnUiThread { navController.currentDestination?.route })
        assertMenuIsRoot()
    }

    /**
     * Taps [button] twice. With no time between the taps no frame is drawn, so the first tap's
     * transition has not started yet; otherwise the second tap lands [millisBetween] into it.
     */
    private fun doubleTap(button: String, millisBetween: Long = 0) {
        composeRule.onNodeWithText(button).performClick()
        if (millisBetween > 0) {
            composeRule.mainClock.advanceTimeBy(millisBetween)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(button).performClick()
    }

    private fun assertMenuSurvived() {
        assertEquals(
            "the menu should still be the current destination",
            Routes.MENU,
            composeRule.runOnUiThread { navController.currentDestination?.route },
        )
        awaitRoute(Routes.MENU)
        assertMenuIsRoot()
        composeRule.onNodeWithText("Play").assertExists()
    }

    /** [route] lies directly on the menu (one entry, not two), so one back shows the menu. */
    private fun assertOpenedOnce(route: String) {
        awaitRoute(route)
        assertEquals(
            "only one $route entry should lie on the menu",
            Routes.MENU,
            composeRule.runOnUiThread { navController.previousBackStackEntry?.destination?.route },
        )
        if (route == Routes.GAME) leaveGameWithBack() else pressSystemBack()
        awaitRoute(Routes.MENU)
        assertMenuIsRoot()
        composeRule.onNodeWithText("Play").assertExists()
    }

    /** Leaves a running game: the first Back pauses it, the second goes back. See APP.md section 6. */
    private fun leaveGameWithBack() {
        pressSystemBack()
        composeRule.advanceFramesUntil("the pause overlay") {
            composeRule.onAllNodesWithText("Resume").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "the first back should only pause",
            Routes.GAME,
            composeRule.runOnUiThread { navController.currentDestination?.route },
        )
        pressSystemBack()
    }

    private fun sendToBackgroundAndReturn() {
        val scenario = composeRule.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
    }

    /**
     * Waits until [route] is the current destination and the exit transition of the previous screen
     * has finished. A game route also has to show its game on the full screen, so that the board and
     * the buttons no longer move.
     */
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
        if (route == Routes.GAME || route == Routes.GAME_CONTINUE) awaitGameOnFullScreen()
    }

    private fun awaitGameOnFullScreen() {
        composeRule.advanceFramesUntilPlayfield()
        composeRule.awaitSystemBars(activity, visible = false)
        composeRule.mainClock.advanceTimeByFrame()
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
